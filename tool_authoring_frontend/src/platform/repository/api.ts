// The UNICHE Repository, as the authoring app sees it: through the tool's backend, always.
//
// The browser never calls the Repository itself. The backend forwards the user's token, checks
// what comes back and keeps the provenance; see docs/repository_integration.
//
// Platform layer: the same for every UNICHE tool. It knows a project id and an asset id and
// nothing else about the tool's pages.
import { apiJson, apiSend } from '../http'

/** One search result, already cut down by the backend to what a list shows. */
export interface RepositorySearchResult {
  id: string
  title: string
  type: string
  creators: string | null
  license: string | null
  source: string
  readOnly: boolean
  hasPreview: boolean
  /** Why it cannot be imported, in words for the user; null when it can. */
  blocked: string | null
}

export interface RepositorySearchPage {
  items: RepositorySearchResult[]
  nextCursor: string | null
}

// --- the Repository's metadata object (AssetMetadata in its OpenAPI document) ---

export interface LocalizedText {
  lang: string
  value: string
  machineTranslated?: boolean
}

export interface AssetMetadata {
  identity: {
    type: string
    title: LocalizedText[]
    description?: LocalizedText[]
    subjects?: { label: string; uri: string }[]
    keywords?: string[]
    creators?: { name: string; role?: string; uri?: string }[]
  }
  place?: { places?: { role: string; name: string; uri?: string; lat?: number; lon?: number }[] }
  time?: {
    dates?: { raw: string; from?: string; to?: string }[]
    periods?: { label: string; uri?: string }[]
  }
  rights?: { copyrightStatement?: string; license?: string }
}

/** A linked asset as the Repository describes it now. */
export interface RepositoryInfo {
  /** False when the Repository no longer has the asset (or no longer shows it to this user). */
  available: boolean
  assetId: string
  visibility: 'public' | 'private' | null
  readOnly: boolean | null
  source: string | null
  externalIds: { provider: string; identifier: string; url: string | null }[] | null
  ownedByYou: boolean | null
  /** The Repository has a newer version than the one the project's copy was taken from. */
  newerVersion: boolean | null
  metadata: AssetMetadata | null
}

/** Searches the Repository for assets of one kind. It matches title and creator only. */
export function searchRepository(
  projectId: string,
  query: string,
  kind: string,
  cursor?: string,
): Promise<RepositorySearchPage> {
  const params = new URLSearchParams({ q: query, kind })
  if (cursor) params.set('cursor', cursor)
  return apiJson(`/projects/${projectId}/repository/assets?${params}`)
}

/** Path of a search result's preview image, for AuthedImage. */
export function repositoryPreviewPath(projectId: string, repositoryAssetId: string): string {
  return `/projects/${projectId}/repository/assets/${encodeURIComponent(repositoryAssetId)}/preview`
}

/** Copies a Repository asset into the project. The page reloads its assets afterwards. */
export async function importFromRepository(projectId: string, repositoryAssetId: string): Promise<void> {
  await apiSend('POST', `/projects/${projectId}/assets/import`, { repositoryAssetId })
}

export function getRepositoryInfo(projectId: string, assetId: string): Promise<RepositoryInfo> {
  return apiJson(`/projects/${projectId}/assets/${assetId}/repository`)
}

/** Creates the asset at the Repository. It cannot be undone from the tool. */
export async function exportToRepository(
  projectId: string,
  assetId: string,
  metadata: AssetMetadata,
  visibility: 'private' | 'public',
): Promise<void> {
  await apiSend('POST', `/projects/${projectId}/assets/${assetId}/export`, { metadata, visibility })
}

/** Only http(s) links are ever put into an href; the Repository's data is not trusted for that. */
export function webLink(value: string | null | undefined): string | null {
  return value && /^https?:\/\//.test(value) ? value : null
}
