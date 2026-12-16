// Connectivity and identity checks, shown on the diagnostics panel.
import { apiJson, publicJson } from '../platform/http'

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

/** Anonymous: browser → Traefik → backend → database. */
export function ping(): Promise<Ping> {
  return publicJson('/ping')
}

/** The caller's identity as the backend read it from the validated token. */
export function me(): Promise<Me> {
  return apiJson('/me')
}
