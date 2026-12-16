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

/**
 * Where an asset comes from and under which terms it is shown. Present for assets that are linked
 * to the UNICHE Repository; the backend serves it from its own copy, without asking the Repository.
 */
export interface Attribution {
  source: string | null
  title: string | null
  creators: string | null
  license: string | null
  url: string | null
}

export interface Asset {
  id: string
  filename: string
  /** `image`, or a kind that is shown by its thumbnail (`3d`). */
  kind: string
  hasThumbnail: boolean
  attribution: Attribution | null
}

export interface Project extends ProjectSummary {
  description: string
  assets: Asset[]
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

/** The image that shows an asset: the asset itself, or its thumbnail when it is not an image. */
export function assetImageUrl(projectId: string, asset: Asset): string {
  return `${publicBaseUrl}/projects/${projectId}/assets/${asset.id}/${asset.hasThumbnail ? 'thumbnail' : 'content'}`
}

/** The asset's own file, for a download link. */
export function assetFileUrl(projectId: string, asset: Asset): string {
  return `${publicBaseUrl}/projects/${projectId}/assets/${asset.id}/content`
}

/** Only http(s) links are put into an href. */
export function webLink(value: string | null): string | null {
  return value && /^https?:\/\//.test(value) ? value : null
}

/** A short name for a licence link, e.g. "CC BY 4.0"; the link itself when it is not a known one. */
export function licenseLabel(license: string): string {
  const cc = license.match(/creativecommons\.org\/licenses\/([a-z-]+)\/([0-9.]+)/)
  if (cc) return `CC ${cc[1].toUpperCase()} ${cc[2]}`
  if (license.includes('creativecommons.org/publicdomain/zero')) return 'CC0'
  if (license.includes('creativecommons.org/publicdomain/mark')) return 'Public Domain'
  return 'Rights statement'
}
