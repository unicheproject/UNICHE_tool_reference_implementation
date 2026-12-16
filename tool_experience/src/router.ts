import { createRouter, createWebHistory } from 'vue-router'

export const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', name: 'projects', component: () => import('./views/ProjectsView.vue') },
    { path: '/projects/:projectId', name: 'project', component: () => import('./views/ProjectView.vue'), props: true },
    { path: '/:pathMatch(.*)*', redirect: '/' },
  ],
})
