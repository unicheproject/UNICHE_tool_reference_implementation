// Base URL of the authoring API, ending in /api/v1. It is another origin than this app, so every
// call here is a cross-origin request that the backend's CORS allow-list has to permit.
export const apiBaseUrl: string = import.meta.env.VITE_API_BASE_URL

export interface Ping {
  service: string
  time: string
  database: string
}

// This app is anonymous: it has no sign-in and sends no token, so it can use only the endpoints
// under /public. A 401 here is a bug, never a cue to redirect anywhere.
async function getPublic<T>(path: string): Promise<T> {
  const response = await fetch(`${apiBaseUrl}/public${path}`)
  if (!response.ok) {
    throw new Error(`${response.status} ${response.statusText}`)
  }
  return response.json()
}

export function ping(): Promise<Ping> {
  return getPublic<Ping>('/ping')
}
