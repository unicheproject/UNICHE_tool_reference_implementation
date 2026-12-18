// One project. Each kind of change has its own call because each has a different owner:
//   title, image   → the Catalogue (anyone who may edit the project: managers of the organisation,
//                                   its curators, its creator while a member, admins)
//   description    → this tool     (anyone who may edit the project)
//   publication    → this tool     (managers of the organisation and admins only)
import { apiDelete, apiJson, apiSend, apiUpload } from '../platform/http'

export interface Project {
  /** The Catalogue's project UUID: the one id of a project everywhere on the platform. */
  id: string
  orgId: string
  /** The title. Owned by the Catalogue. */
  name: string
  slug: string
  status: string
  hasImage: boolean
  /** Tool field. */
  description: string
  /** Tool field: whether the anonymous experience app shows the project. */
  published: boolean
  /** The user manages the organisation (manager or admin). Kept for older code; same as canPublish. */
  canManage: boolean
  /** Archived in the Catalogue: shown, not changed. */
  readOnly: boolean
  /** The user may change the title and the image. A hint for the UI; the server decides. */
  canEditDetails: boolean
  /** The user may publish or unpublish (managers of the organisation and admins). A hint for the UI. */
  canPublish: boolean
}

/** Opens a project. The backend checks access with the Catalogue on every call. */
export function getProject(projectId: string): Promise<Project> {
  return apiJson(`/projects/${projectId}`)
}

export function renameProject(projectId: string, name: string): Promise<Project> {
  return apiSend('PUT', `/projects/${projectId}/title`, { name })
}

export function describeProject(projectId: string, description: string): Promise<Project> {
  return apiSend('PUT', `/projects/${projectId}/description`, { description })
}

export function setPublished(projectId: string, published: boolean): Promise<Project> {
  return apiSend('PUT', `/projects/${projectId}/publication`, { published })
}

/** Path of the project's image, for AuthedImage. */
export function projectImagePath(projectId: string): string {
  return `/projects/${projectId}/image`
}

export function uploadProjectImage(projectId: string, file: File): Promise<Project> {
  return apiUpload(`/projects/${projectId}/image`, file)
}

export function removeProjectImage(projectId: string): Promise<void> {
  return apiDelete(`/projects/${projectId}/image`)
}
