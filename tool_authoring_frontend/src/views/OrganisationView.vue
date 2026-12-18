<script setup lang="ts">
// Second page: one organisation, its projects of this tool, and "New project" for those who manage
// the organisation.
import { computed, onMounted, ref, watch } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import AuthedImage from '../components/AuthedImage.vue'
import ErrorNotice from '../components/ErrorNotice.vue'
import {
  SLUG_PATTERN,
  createProject,
  getOrganisation,
  listProjects,
  organisationImagePath,
  slugify,
  type Organisation,
} from '../api/organisations'
import type { Project } from '../api/projects'

const props = defineProps<{ orgId: string }>()
const router = useRouter()

const organisation = ref<Organisation | null>(null)
const projects = ref<Project[] | null>(null)
const error = ref<unknown>(null)

async function load() {
  error.value = null
  try {
    ;[organisation.value, projects.value] = await Promise.all([
      getOrganisation(props.orgId),
      listProjects(props.orgId),
    ])
  } catch (e) {
    error.value = e
  }
}

onMounted(load)

// --- new project form ---

const creating = ref(false)
const name = ref('')
const slug = ref('')
const description = ref('')
// The slug follows the title until the user edits it themselves.
const slugTouched = ref(false)
const createError = ref<unknown>(null)
const saving = ref(false)

watch(name, (value) => {
  if (!slugTouched.value) {
    slug.value = slugify(value)
  }
})

const slugValid = computed(() => SLUG_PATTERN.test(slug.value))
const canSubmit = computed(() => name.value.trim().length > 0 && slugValid.value && !saving.value)

async function submit() {
  saving.value = true
  createError.value = null
  try {
    const project = await createProject(props.orgId, {
      name: name.value,
      slug: slug.value,
      description: description.value,
    })
    await router.push({ name: 'project', params: { projectId: project.id } })
  } catch (e) {
    createError.value = e
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <nav class="breadcrumb"><RouterLink to="/">Organisations</RouterLink></nav>
  <ErrorNotice v-if="error" :error="error" @retry="load" />
  <p v-else-if="!organisation || projects === null" class="loading">Loading…</p>
  <template v-else>
    <div class="title-row">
      <AuthedImage
        v-if="organisation.hasImage"
        :path="organisationImagePath(organisation.id)"
        :alt="`Image of ${organisation.name}`"
        class="thumb large"
        data-testid="organisation-image"
      />
      <h1 data-testid="organisation-name">{{ organisation.name }}</h1>
    </div>

    <div class="section-head">
      <h2>Projects</h2>
      <button
        v-if="(organisation.canCreateProject ?? organisation.canManage) && !creating"
        type="button"
        class="primary"
        data-testid="new-project"
        @click="creating = true"
      >
        New project
      </button>
    </div>

    <form v-if="creating" class="panel" data-testid="new-project-form" @submit.prevent="submit">
      <label>
        Title
        <input v-model="name" type="text" maxlength="200" required data-testid="new-project-name" />
      </label>
      <label>
        Slug
        <input
          v-model="slug"
          type="text"
          maxlength="63"
          required
          data-testid="new-project-slug"
          @input="slugTouched = true"
        />
        <small :class="{ 'error-text': slug.length > 0 && !slugValid }">
          2 to 63 lower-case letters, digits or hyphens. It identifies the project on the platform
          and cannot be changed later.
        </small>
      </label>
      <label>
        Description
        <textarea v-model="description" rows="4" data-testid="new-project-description"></textarea>
      </label>
      <ErrorNotice v-if="createError" :error="createError" @retry="submit" />
      <div class="actions">
        <button type="submit" class="primary" :disabled="!canSubmit" data-testid="new-project-submit">
          {{ saving ? 'Creating…' : 'Create project' }}
        </button>
        <button type="button" @click="creating = false">Cancel</button>
      </div>
    </form>

    <p v-if="projects.length === 0" class="empty" data-testid="no-projects">
      No projects yet.
      <template v-if="!(organisation.canCreateProject ?? organisation.canManage)">
        A manager or member of the organisation creates projects and shares them with you.
      </template>
    </p>
    <ul v-else class="list" data-testid="projects">
      <li v-for="project in projects" :key="project.id">
        <RouterLink :to="{ name: 'project', params: { projectId: project.id } }">
          {{ project.name }}
        </RouterLink>
        <span v-if="project.published" class="badge">Published</span>
        <span v-if="project.readOnly" class="badge muted">Archived</span>
      </li>
    </ul>
  </template>
</template>
