// The one place that talks HTTP to the tool backend. Every call a view makes goes through here, so
// the rules live in one file: attach a fresh token, turn failures into ApiError, and send the user
// back through the IdP when the backend no longer accepts the session.
//
// Platform layer: identical for every UNICHE tool. The modules in ../api build on it.
import { getToken, login } from './auth'

/** Base URL of the tool backend, ending in /api/v1. Another origin than this app (CORS). */
export const apiBaseUrl: string = import.meta.env.VITE_API_BASE_URL

/**
 * A failed API call. `status` drives what the UI does, `message` is what it shows:
 *   401  not signed in any more   → the user is redirected to the IdP
 *   403  signed in, not allowed   → explain
 *   404  no access, or gone       → "not found"; the platform does not say which
 *   409  refused (taken, archived) → show the message
 *   503  a platform service is down → say so and offer a retry; never show it as "nothing here"
 *   0    the request did not reach the backend (network, CORS)
 */
export class ApiError extends Error {
  readonly status: number
  readonly code: string

  constructor(status: number, code: string, message: string) {
    super(message)
    this.status = status
    this.code = code
  }
}

const FALLBACK_MESSAGES: Record<number, string> = {
  403: 'You are not allowed to do this.',
  404: 'Not found.',
  413: 'The file is too large.',
  503: 'The UNICHE platform is temporarily unavailable. Please try again.',
}

async function send(path: string, init: RequestInit, authenticated: boolean): Promise<Response> {
  const headers = new Headers(init.headers)
  if (authenticated) {
    const token = await getToken()
    if (!token) {
      await login()
      throw new ApiError(401, 'UNAUTHORIZED', 'You are signed out.')
    }
    headers.set('Authorization', `Bearer ${token}`)
  }
  let response: Response
  try {
    response = await fetch(`${apiBaseUrl}${path}`, { ...init, headers })
  } catch {
    // A CORS rejection also lands here; the browser console has the reason.
    throw new ApiError(0, 'NETWORK', 'The backend could not be reached.')
  }
  if (response.ok) {
    return response
  }
  if (response.status === 401 && authenticated) {
    await login()
  }
  // The backend's error body is {code, message}.
  const body = await response.json().catch(() => null)
  throw new ApiError(
    response.status,
    body?.code ?? 'ERROR',
    body?.message ?? FALLBACK_MESSAGES[response.status] ?? `The request failed (${response.status}).`,
  )
}

/** A protected call that answers JSON. */
export async function apiJson<T>(path: string, init: RequestInit = {}): Promise<T> {
  return (await send(path, init, true)).json()
}

/** A protected call with a JSON body. */
export function apiSend<T>(method: 'POST' | 'PUT', path: string, body: unknown): Promise<T> {
  return apiJson<T>(path, {
    method,
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  })
}

/**
 * A protected file upload: a multipart form with the file in a part named "file", plus whatever
 * else the route takes (other files, plain fields).
 */
export function apiUpload<T>(path: string, file: File, more: Record<string, File | string> = {}): Promise<T> {
  const form = new FormData()
  form.append('file', file)
  for (const [name, value] of Object.entries(more)) {
    form.append(name, value)
  }
  return apiJson<T>(path, { method: 'POST', body: form })
}

/** A protected call without a response body. */
export async function apiDelete(path: string): Promise<void> {
  await send(path, { method: 'DELETE' }, true)
}

/**
 * Bytes behind a protected route. An <img src> cannot carry the bearer token, so images are
 * fetched here and shown through an object URL (see components/AuthedImage.vue).
 */
export async function apiBlob(path: string): Promise<Blob> {
  return (await send(path, {}, true)).blob()
}

/** An anonymous call; works signed out. */
export async function publicJson<T>(path: string): Promise<T> {
  return (await send(`/public${path}`, {}, false)).json()
}
