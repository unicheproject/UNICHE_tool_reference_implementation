// Images attached to a project. They are the tool's own content; the Catalogue does not know them.
import { apiDelete, apiJson, apiUpload } from '../platform/http'

export interface Asset {
  id: string
  filename: string
  contentType: string
  sizeBytes: number
  createdAt: string
}

export function listAssets(projectId: string): Promise<Asset[]> {
  return apiJson(`/projects/${projectId}/assets`)
}

export function uploadAsset(projectId: string, file: File): Promise<Asset> {
  return apiUpload(`/projects/${projectId}/assets`, file)
}

export function removeAsset(projectId: string, assetId: string): Promise<void> {
  return apiDelete(`/projects/${projectId}/assets/${assetId}`)
}

/** Path of an asset's bytes, for AuthedImage. */
export function assetContentPath(projectId: string, assetId: string): string {
  return `/projects/${projectId}/assets/${assetId}/content`
}

/** What the upload control accepts; the backend checks the bytes again. */
export const ACCEPTED_IMAGES = 'image/png,image/jpeg,image/webp'
