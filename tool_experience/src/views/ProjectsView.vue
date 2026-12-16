<script setup lang="ts">
// Published projects. The ping at the bottom proves the chain browser → Traefik → backend →
// database, which is all this app ever uses.
import { onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'
import { listProjects, ping, projectImageUrl, type Ping, type ProjectSummary } from '../api'

const projects = ref<ProjectSummary[] | null>(null)
const error = ref<string | null>(null)
const pingResult = ref<Ping | null>(null)

async function load() {
  error.value = null
  try {
    projects.value = await listProjects()
    pingResult.value = await ping()
  } catch (e) {
    error.value = e instanceof Error ? e.message : String(e)
  }
}

onMounted(load)
</script>

<template>
  <h1>Projects</h1>
  <section v-if="error" class="failed" data-testid="ping-failed">
    <p>{{ error }}</p>
    <button type="button" @click="load">Try again</button>
  </section>
  <p v-else-if="projects === null" class="loading">Loading…</p>
  <p v-else-if="projects.length === 0" class="empty" data-testid="no-projects">Nothing has been published yet.</p>
  <ul v-else class="cards" data-testid="projects">
    <li v-for="project in projects" :key="project.id">
      <RouterLink :to="{ name: 'project', params: { projectId: project.id } }" class="card">
        <img v-if="project.hasImage" :src="projectImageUrl(project.id)" :alt="`Image of ${project.name}`" class="card-image" />
        <span class="card-title">{{ project.name }}</span>
        <span v-if="project.organisation" class="hint">{{ project.organisation }}</span>
      </RouterLink>
    </li>
  </ul>
  <p v-if="pingResult" class="hint footer" data-testid="ping-ok">
    {{ pingResult.service }} · {{ pingResult.database }}
  </p>
</template>
