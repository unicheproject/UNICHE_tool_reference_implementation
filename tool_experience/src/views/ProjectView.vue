<script setup lang="ts">
// One published project, read-only.
import { onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'
import { ApiError, assetUrl, getProject, projectImageUrl, type Project } from '../api'

const props = defineProps<{ projectId: string }>()

const project = ref<Project | null>(null)
const notFound = ref(false)
const error = ref<string | null>(null)

onMounted(async () => {
  try {
    project.value = await getProject(props.projectId)
  } catch (e) {
    if (e instanceof ApiError && e.status === 404) {
      notFound.value = true
    } else {
      error.value = e instanceof Error ? e.message : String(e)
    }
  }
})
</script>

<template>
  <nav class="breadcrumb"><RouterLink to="/">Projects</RouterLink></nav>
  <p v-if="notFound" class="empty" data-testid="not-published">This project is not available.</p>
  <section v-else-if="error" class="failed">
    <p>{{ error }}</p>
  </section>
  <p v-else-if="!project" class="loading">Loading…</p>
  <article v-else data-testid="project">
    <h1 data-testid="project-title">{{ project.name }}</h1>
    <p v-if="project.organisation" class="hint" data-testid="project-organisation">{{ project.organisation }}</p>
    <img
      v-if="project.hasImage"
      :src="projectImageUrl(project.id)"
      :alt="`Image of ${project.name}`"
      class="cover"
      data-testid="project-image"
    />
    <!-- Plain text, rendered as text: line breaks are kept by CSS, nothing is interpreted as HTML. -->
    <p class="prose" data-testid="project-description">{{ project.description }}</p>
    <ul v-if="project.assets.length" class="assets" data-testid="assets">
      <li v-for="asset in project.assets" :key="asset.id">
        <img :src="assetUrl(project.id, asset.id)" :alt="asset.filename" loading="lazy" />
      </li>
    </ul>
  </article>
</template>
