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
  /**
   * The same reason for the program: ALREADY_IMPORTED (not a problem, the project has it),
   * FILE_PENDING (may work later), FILE_MISSING, UNSUPPORTED_TYPE, TOO_LARGE, NO_THUMBNAIL.
   */
  blockedCode: string | null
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

/**
 * What the tool made of an import or export: the project asset. Only the fields these popups use;
 * the tool's own asset type has more.
 */
export interface LinkedAsset {
  id: string
  filename: string
  repository: {
    assetId: string
    attribution: { title: string | null; creators: string | null; license: string | null; source: string | null }
  } | null
}

/** Copies a Repository asset into the project and returns the new project asset. */
export function importFromRepository(projectId: string, repositoryAssetId: string): Promise<LinkedAsset> {
  return apiSend('POST', `/projects/${projectId}/assets/import`, { repositoryAssetId })
}

export function getRepositoryInfo(projectId: string, assetId: string): Promise<RepositoryInfo> {
  return apiJson(`/projects/${projectId}/assets/${assetId}/repository`)
}

export type Visibility = 'private' | 'public'

/** An export that was started and did not finish; the next attempt can only resume it. */
export interface PendingExport {
  title: string
  visibility: Visibility
  startedAt: string
}

/** The Repository's answer to an export, as the backend recorded it. */
export interface ExportResult {
  asset: LinkedAsset
  /** The visibility the Repository reports for the created asset. */
  visibility: Visibility
  /** True when this finished an export started earlier, with the values of then. */
  resumed: boolean
}

/**
 * Creates the asset at the Repository. It cannot be undone from the tool. If an earlier export of
 * the same asset did not finish, the backend refuses different values (409 EXPORT_PENDING): use
 * resumeExport instead.
 */
export function exportToRepository(
  projectId: string,
  assetId: string,
  metadata: AssetMetadata,
  visibility: Visibility,
): Promise<ExportResult> {
  return apiSend('POST', `/projects/${projectId}/assets/${assetId}/export`, { metadata, visibility })
}

/** Finishes an unfinished export with the values it was started with. */
export function resumeExport(projectId: string, assetId: string): Promise<ExportResult> {
  return apiSend('POST', `/projects/${projectId}/assets/${assetId}/export`, { resume: true })
}

/** Only http(s) links are ever put into an href; the Repository's data is not trusted for that. */
export function webLink(value: string | null | undefined): string | null {
  return value && /^https?:\/\//.test(value) ? value : null
}
