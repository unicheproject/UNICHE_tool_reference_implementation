import { getToken, login } from './auth'

// Base URL of the authoring API, ending in /api/v1. It is another origin than this app, so every
// call here is a cross-origin request that the backend's CORS allow-list has to permit.
export const apiBaseUrl: string = import.meta.env.VITE_API_BASE_URL

export interface Ping {
  service: string
  time: string
  database: string
}

export interface Me {
  subject: string
  username: string | null
  email: string | null
  name: string | null
  serviceAccount: boolean
}

// Every protected call goes through here: it attaches a fresh access token, and when the backend
// does not accept it, the session is over and the user goes back through the IdP.
async function authorizedFetch(path: string, init: RequestInit = {}): Promise<Response> {
  const token = await getToken()
  if (!token) {
    await login()
    throw new Error('Not signed in')
  }
  const headers = new Headers(init.headers)
  headers.set('Authorization', `Bearer ${token}`)
  const response = await fetch(`${apiBaseUrl}${path}`, { ...init, headers })
  if (response.status === 401) {
    await login()
  }
  return response
}

async function json<T>(response: Response): Promise<T> {
  if (!response.ok) {
    throw new Error(`${response.status} ${response.statusText}`)
  }
  return response.json()
}

/** Anonymous connectivity check; works signed out. */
export async function ping(): Promise<Ping> {
  return json<Ping>(await fetch(`${apiBaseUrl}/public/ping`))
}

/** The caller's identity as the backend read it from the validated token. */
export async function me(): Promise<Me> {
  return json<Me>(await authorizedFetch('/me'))
}
