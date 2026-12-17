// The assets attached to a project: images, and the other kinds the backend lists. They are the
// tool's own content; the Catalogue does not know them. Some are linked to an asset at the UNICHE
// Repository (imported from it or exported to it); the calls that talk to the Repository are in
// ../platform/repository/api.ts.
import { apiDelete, apiJson, apiUpload } from '../platform/http'
import type { PendingExport } from '../platform/repository/api'

/**
 * A kind of asset the tool handles, as the backend defines it (GET /asset-kinds). The frontend
 * takes its file choosers and its search filter from this list and hard-codes none of it.
 */
export interface AssetKind {
  name: string
  label: string
  /** The asset type the UNICHE Repository uses for this kind. */
  repositoryType: string
  mediaTypes: string[]
  /** File name endings, for the file chooser. */
  extensions: string[]
  maxBytes: number
  /** The file cannot be shown as it is (a 3D model): a preview image must come with it. */
  requiresThumbnail: boolean
}

/** What is shown next to an asset that came from, or went to, the Repository. */
export interface Attribution {
  source: string | null
  title: string | null
  creators: string | null
  license: string | null
  url: string | null
}

export interface RepositoryLink {
  assetId: string
  direction: 'imported' | 'exported'
  linkedAt: string
  linkedByYou: boolean
  attribution: Attribution
}

export interface Asset {
  id: string
  kind: string
  filename: string
  contentType: string
  sizeBytes: number
  createdAt: string
  hasThumbnail: boolean
  /** Null for an asset uploaded from a computer and never exported. */
  repository: RepositoryLink | null
  /** An export to the Repository was started and did not finish; null otherwise. */
  pendingExport: PendingExport | null
}

export function listAssetKinds(): Promise<AssetKind[]> {
  return apiJson('/asset-kinds')
}

export function listAssets(projectId: string): Promise<Asset[]> {
  return apiJson(`/projects/${projectId}/assets`)
}

/** Upload from the user's computer. A kind that requires a thumbnail is refused without one. */
export function uploadAsset(projectId: string, kind: string, file: File, thumbnail?: File): Promise<Asset> {
  return apiUpload(`/projects/${projectId}/assets`, file, thumbnail ? { kind, thumbnail } : { kind })
}

/** Removes the asset from the project. Nothing is deleted at the UNICHE Repository. */
export function removeAsset(projectId: string, assetId: string): Promise<void> {
  return apiDelete(`/projects/${projectId}/assets/${assetId}`)
}

/** Path of the image that shows the asset, for AuthedImage: the asset itself, or its thumbnail. */
export function assetPreviewPath(projectId: string, asset: Asset): string {
  return `/projects/${projectId}/assets/${asset.id}/${asset.hasThumbnail ? 'thumbnail' : 'content'}`
}

/** What the image upload controls accept; the backend checks the bytes again. */
export const ACCEPTED_IMAGES = 'image/png,image/jpeg,image/webp'
