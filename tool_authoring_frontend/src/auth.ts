// Sign-in against the UNICHE IdP (docs/idp_integration/frontend.md): Authorization Code + PKCE as
// a public client, tokens in memory only, silent SSO at startup, refresh before each API call.
import Keycloak from 'keycloak-js'

export const idp = {
  url: import.meta.env.VITE_IDP_URL,
  realm: import.meta.env.VITE_REALM,
  clientId: import.meta.env.VITE_CLIENT_ID,
}

// keycloak-js keeps the tokens on this object, in memory. Nothing is written to web storage, so a
// reload has no tokens and gets them again through the silent SSO check.
const keycloak = new Keycloak(idp)

export interface UserProfile {
  subject: string
  username?: string
  email?: string
  name?: string
}

export interface AuthState {
  authenticated: boolean
  /**
   * Set when the silent check got no answer. The user is then treated as signed out and can still
   * sign in with the button; the usual cause is this origin missing from the realm's
   * Content-Security-Policy frame-ancestors (docs/idp_integration/keycloak-client-setup.md).
   */
  silentCheckFailed: boolean
}

// How long to wait for the hidden iframe. A healthy check answers well within a second; the
// keycloak-js default of ten seconds would keep the page blank that long when it is blocked.
const SILENT_CHECK_TIMEOUT_MS = 3000

/**
 * Runs once, before the app mounts. It completes a login redirect if the URL carries one, and
 * otherwise asks the IdP, in a hidden iframe, whether a session already exists.
 */
export async function initAuth(): Promise<AuthState> {
  try {
    const authenticated = await keycloak.init({
      onLoad: 'check-sso',
      pkceMethod: 'S256',
      silentCheckSsoRedirectUri: `${window.location.origin}/silent-check-sso.html`,
      messageReceiveTimeout: SILENT_CHECK_TIMEOUT_MS,
      // No periodic session polling: a failed token refresh already reveals an ended session.
      checkLoginIframe: false,
    })
    return { authenticated, silentCheckFailed: false }
  } catch {
    return { authenticated: false, silentCheckFailed: true }
  } finally {
    removeOidcParamsFromUrl()
  }
}

const OIDC_RESPONSE_PARAMS = ['code', 'state', 'session_state', 'iss', 'error', 'error_description']

// The code has been exchanged by now; drop what the redirect left in the address bar and keep the
// application's own query parameters.
function removeOidcParamsFromUrl(): void {
  const url = new URL(window.location.href)
  const fragment = new URLSearchParams(url.hash.replace(/^#/, ''))
  const inQuery = OIDC_RESPONSE_PARAMS.some((p) => url.searchParams.has(p))
  const inFragment = OIDC_RESPONSE_PARAMS.some((p) => fragment.has(p))
  if (!inQuery && !inFragment) {
    return
  }
  OIDC_RESPONSE_PARAMS.forEach((p) => url.searchParams.delete(p))
  if (inFragment) {
    url.hash = ''
  }
  window.history.replaceState(window.history.state, '', url)
}

/** Redirects to the IdP and comes back to the current page. */
export function login(): Promise<void> {
  return keycloak.login({ redirectUri: window.location.href })
}

/** Ends the session at the IdP, which signs the user out of every UNICHE application. */
export function logout(): Promise<void> {
  return keycloak.logout({ redirectUri: `${window.location.origin}/` })
}

/**
 * A valid access token, refreshed first if it expires within `minValiditySeconds`. Undefined when
 * the user is not signed in or the session is over.
 */
export async function getToken(minValiditySeconds = 30): Promise<string | undefined> {
  if (!keycloak.authenticated) {
    return undefined
  }
  try {
    await keycloak.updateToken(minValiditySeconds)
  } catch {
    return undefined
  }
  return keycloak.token
}

/** Identity for display. It says who the user is, never what they may do. */
export function profile(): UserProfile | null {
  const claims = keycloak.tokenParsed
  if (!claims) {
    return null
  }
  return {
    subject: claims.sub ?? '',
    username: claims.preferred_username as string | undefined,
    email: claims.email as string | undefined,
    name: claims.name as string | undefined,
  }
}
