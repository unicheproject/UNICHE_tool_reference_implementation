// Organisations the signed-in user can work in. Tool layer: these routes are this tool's own API
// (OrganisationController in the backend), which answers with the Catalogue's data for this user.
import { apiJson, apiSend } from '../platform/http'
import type { Project } from './projects'

export interface Organisation {
  id: string
  name: string
  slug: string
  hasImage: boolean
  /** The user manages the organisation (manager or admin). A hint for the UI; the server decides. */
  canManage: boolean
  /** The user may create projects here (manager, member or admin). A hint for the UI. */
  canCreateProject: boolean
}

export interface NewProject {
  name: string
  slug: string
  description: string
}

/** The organisations to choose from; empty when the user belongs to none. */
export function listOrganisations(): Promise<Organisation[]> {
  return apiJson('/organisations')
}

export function getOrganisation(orgId: string): Promise<Organisation> {
  return apiJson(`/organisations/${orgId}`)
}

/** Path of the organisation's image, for AuthedImage. */
export function organisationImagePath(orgId: string): string {
  return `/organisations/${orgId}/image`
}

/** The organisation's projects of this tool that the user can see. */
export function listProjects(orgId: string): Promise<Project[]> {
  return apiJson(`/organisations/${orgId}/projects`)
}

/** Creates a project in the Catalogue, for this tool. Managers of the organisation only. */
export function createProject(orgId: string, project: NewProject): Promise<Project> {
  return apiSend('POST', `/organisations/${orgId}/projects`, project)
}

/**
 * Derives a slug from a title: lower case, accents removed, anything else becomes a hyphen. The
 * result follows the Catalogue's rule ([a-z0-9][a-z0-9-]{1,62}) or is empty, in which case the
 * user types one (a title in a non-Latin script yields nothing).
 */
export function slugify(title: string): string {
  return title
    .normalize('NFD')
    .replace(/[̀-ͯ]/g, '')
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '')
    .slice(0, 63)
    .replace(/-+$/, '')
}

export const SLUG_PATTERN = /^[a-z0-9][a-z0-9-]{1,62}$/
