// The three pages of the authoring tool. Every address is shareable: opening one signed out goes
// through the IdP and comes back to the same address.
import { createRouter, createWebHistory, type Router } from 'vue-router'

/**
 * Builds the router. Call it only after authentication has settled: the history reads the address
 * the moment it is created, and before that the address may still carry the login redirect's
 * parameters (#state=…&code=…), which the router would then put back.
 */
export function createAppRouter(): Router {
  return createRouter({
    history: createWebHistory(),
  routes: [
    {
      path: '/',
      name: 'organisations',
      component: () => import('./views/OrganisationsView.vue'),
      // The UNICHE Portal links to a tool with ?project={uuid}. Send that straight to the project.
      beforeEnter: (to) =>
        typeof to.query.project === 'string'
          ? { name: 'project', params: { projectId: to.query.project } }
          : true,
    },
    {
      path: '/organisations/:orgId',
      name: 'organisation',
      component: () => import('./views/OrganisationView.vue'),
      props: true,
    },
    {
      path: '/projects/:projectId',
      name: 'project',
      component: () => import('./views/ProjectView.vue'),
      props: true,
    },
    { path: '/:pathMatch(.*)*', redirect: '/' },
  ],
  })
}
