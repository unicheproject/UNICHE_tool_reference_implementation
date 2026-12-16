// Everything the experience app asks of the backend.
//
// This app is anonymous: it has no sign-in and sends no token, so it can use only the endpoints
// under /public, which serve published projects from the tool's own database. A 401 here is a
// bug, never a cue to redirect anywhere.
export const apiBaseUrl: string = import.meta.env.VITE_API_BASE_URL

const publicBaseUrl = `${apiBaseUrl}/public`

export interface Ping {
  service: string
  time: string
  database: string
}

export interface ProjectSummary {
  id: string
  name: string
  organisation: string | null
  hasImage: boolean
}

export interface Project extends ProjectSummary {
  description: string
  assets: { id: string; filename: string }[]
}

/** A failed call; `status` 404 means the project is not published (or does not exist). */
export class ApiError extends Error {
  readonly status: number

  constructor(status: number, message: string) {
    super(message)
    this.status = status
  }
}

async function getPublic<T>(path: string): Promise<T> {
  let response: Response
  try {
    response = await fetch(`${publicBaseUrl}${path}`)
  } catch {
    throw new ApiError(0, 'The backend could not be reached.')
  }
  if (!response.ok) {
    throw new ApiError(response.status, response.status === 404 ? 'Not found.' : `The request failed (${response.status}).`)
  }
  return response.json()
}

export function ping(): Promise<Ping> {
  return getPublic('/ping')
}

export function listProjects(): Promise<ProjectSummary[]> {
  return getPublic('/projects')
}

export function getProject(projectId: string): Promise<Project> {
  return getPublic(`/projects/${projectId}`)
}

// Public images need no token, so a plain <img src> works here (unlike in the authoring app).
export function projectImageUrl(projectId: string): string {
  return `${publicBaseUrl}/projects/${projectId}/image`
}

export function assetUrl(projectId: string, assetId: string): string {
  return `${publicBaseUrl}/projects/${projectId}/assets/${assetId}/content`
}
