// Base URL of the authoring API, ending in /api/v1. It is another origin than this app, so every
// call here is a cross-origin request that the backend's CORS allow-list has to permit.
export const apiBaseUrl: string = import.meta.env.VITE_API_BASE_URL

export interface Ping {
  service: string
  time: string
  database: string
}

export async function ping(): Promise<Ping> {
  const response = await fetch(`${apiBaseUrl}/ping`)
  if (!response.ok) {
    throw new Error(`${response.status} ${response.statusText}`)
  }
  return response.json()
}
