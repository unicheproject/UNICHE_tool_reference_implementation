<script setup lang="ts">
// Third page: one project.
//
//   title, image   live in the Catalogue. Only a manager of the organisation (or an admin) may
//                  change them, so the controls are offered only when project.canManage is true.
//   description    lives in this tool. Anyone who can open the project may change it.
//   assets         live in this tool. Anyone who can open the project may add and remove them.
//   publication    lives in this tool. Managers and admins only.
//
// Hiding a control is a courtesy. The backend checks every request again, and a refusal shows up
// here as a message.
import { computed, onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'
import AuthedImage from '../components/AuthedImage.vue'
import ErrorNotice from '../components/ErrorNotice.vue'
import { ACCEPTED_IMAGES, assetContentPath, listAssets, removeAsset, uploadAsset, type Asset } from '../api/assets'
import { getOrganisation, type Organisation } from '../api/organisations'
import {
  describeProject,
  getProject,
  projectImagePath,
  removeProjectImage,
  renameProject,
  setPublished,
  uploadProjectImage,
  type Project,
} from '../api/projects'

const props = defineProps<{ projectId: string }>()

const experienceUrl: string = import.meta.env.VITE_EXPERIENCE_URL

const project = ref<Project | null>(null)
const organisation = ref<Organisation | null>(null)
const assets = ref<Asset[]>([])
const loadError = ref<unknown>(null)
// The last failed change, whatever it was; shown above the page content.
const actionError = ref<unknown>(null)
const busy = ref(false)

const canEdit = computed(() => project.value !== null && !project.value.readOnly)
const canManage = computed(() => canEdit.value && project.value!.canManage)

async function load() {
  loadError.value = null
  try {
    const loaded = await getProject(props.projectId)
    // The organisation is decoration (breadcrumb); the page works without it.
    ;[organisation.value, assets.value] = await Promise.all([
      getOrganisation(loaded.orgId).catch(() => null),
      listAssets(props.projectId),
    ])
    // Set last: the page appears once, complete, and never shows "no assets" while they load.
    title.value = loaded.name
    description.value = loaded.description
    project.value = loaded
  } catch (e) {
    loadError.value = e
  }
}

onMounted(load)

/** Runs one change, shows its failure, and keeps the buttons quiet meanwhile. */
async function change(action: () => Promise<void>) {
  busy.value = true
  actionError.value = null
  try {
    await action()
  } catch (e) {
    actionError.value = e
  } finally {
    busy.value = false
  }
}

// --- title (Catalogue) ---

const title = ref('')
const editingTitle = ref(false)

function saveTitle() {
  return change(async () => {
    project.value = await renameProject(props.projectId, title.value)
    title.value = project.value.name
    editingTitle.value = false
  })
}

function cancelTitle() {
  title.value = project.value!.name
  editingTitle.value = false
}

// --- image (Catalogue) ---

// Bumped after every change so that AuthedImage fetches the same path again.
const imageVersion = ref(0)

function replaceImage(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  return change(async () => {
    project.value = await uploadProjectImage(props.projectId, file)
    imageVersion.value++
  })
}

function deleteImage() {
  return change(async () => {
    await removeProjectImage(props.projectId)
    project.value = await getProject(props.projectId)
    imageVersion.value++
  })
}

// --- description (tool) ---

const description = ref('')
const descriptionChanged = computed(() => project.value !== null && description.value !== project.value.description)

function saveDescription() {
  return change(async () => {
    project.value = await describeProject(props.projectId, description.value)
    description.value = project.value.description
  })
}

// --- publication (tool) ---

function togglePublished() {
  return change(async () => {
    project.value = await setPublished(props.projectId, !project.value!.published)
  })
}

// --- assets (tool) ---

function addAssets(event: Event) {
  const input = event.target as HTMLInputElement
  const files = Array.from(input.files ?? [])
  input.value = ''
  return change(async () => {
    // One after the other: a refusal (wrong type, limit reached) stops the rest and is shown.
    for (const file of files) {
      assets.value.push(await uploadAsset(props.projectId, file))
    }
  })
}

function deleteAsset(asset: Asset) {
  return change(async () => {
    await removeAsset(props.projectId, asset.id)
    assets.value = assets.value.filter((a) => a.id !== asset.id)
  })
}
</script>

<template>
  <nav class="breadcrumb">
    <RouterLink to="/">Organisations</RouterLink>
    <template v-if="organisation">
      /
      <RouterLink :to="{ name: 'organisation', params: { orgId: organisation.id } }">
        {{ organisation.name }}
      </RouterLink>
    </template>
  </nav>

  <ErrorNotice v-if="loadError" :error="loadError" @retry="load" />
  <p v-else-if="!project" class="loading">Loading…</p>
  <template v-else>
    <p v-if="project.readOnly" class="notice" data-testid="archived">
      This project is archived. It can be viewed but not changed.
    </p>
    <ErrorNotice v-if="actionError" :error="actionError" @retry="actionError = null" />

    <!-- Title -->
    <div class="title-row">
      <form v-if="editingTitle" class="inline" @submit.prevent="saveTitle">
        <input v-model="title" type="text" maxlength="200" required aria-label="Title" data-testid="title-input" />
        <button type="submit" class="primary" :disabled="busy || !title.trim()" data-testid="title-save">Save</button>
        <button type="button" @click="cancelTitle">Cancel</button>
      </form>
      <template v-else>
        <h1 data-testid="project-title">{{ project.name }}</h1>
        <button v-if="canManage" type="button" data-testid="title-edit" @click="editingTitle = true">Rename</button>
      </template>
    </div>

    <!-- Publication -->
    <section class="panel row">
      <div>
        <strong data-testid="publication-state">{{ project.published ? 'Published' : 'Not published' }}</strong>
        <p class="hint">
          <template v-if="project.published">
            Visible to everyone in the
            <a :href="`${experienceUrl}/projects/${project.id}`" target="_blank" rel="noopener">experience app</a>.
          </template>
          <template v-else>Only people with access to the project can see it.</template>
        </p>
      </div>
      <button v-if="canManage" type="button" :disabled="busy" data-testid="publication-toggle" @click="togglePublished">
        {{ project.published ? 'Unpublish' : 'Publish' }}
      </button>
    </section>

    <!-- Image -->
    <section>
      <h2>Image</h2>
      <AuthedImage
        v-if="project.hasImage"
        :path="projectImagePath(project.id)"
        :version="imageVersion"
        :alt="`Image of ${project.name}`"
        class="cover"
        data-testid="project-image"
      />
      <p v-else class="empty" data-testid="no-project-image">No image.</p>
      <div v-if="canManage" class="actions">
        <label class="button">
          {{ project.hasImage ? 'Replace image' : 'Upload image' }}
          <input type="file" :accept="ACCEPTED_IMAGES" :disabled="busy" data-testid="project-image-input" @change="replaceImage" />
        </label>
        <button v-if="project.hasImage" type="button" :disabled="busy" data-testid="project-image-remove" @click="deleteImage">
          Remove image
        </button>
      </div>
      <p v-else-if="canEdit" class="hint">Only a manager of the organisation can change the title and the image.</p>
    </section>

    <!-- Description -->
    <section>
      <h2>Description</h2>
      <form v-if="canEdit" @submit.prevent="saveDescription">
        <textarea v-model="description" rows="10" maxlength="20000" aria-label="Description" data-testid="description-input"></textarea>
        <div class="actions">
          <button type="submit" class="primary" :disabled="busy || !descriptionChanged" data-testid="description-save">
            Save description
          </button>
          <span v-if="!descriptionChanged" class="hint" data-testid="description-saved">Saved</span>
        </div>
      </form>
      <p v-else class="prose">{{ project.description }}</p>
    </section>

    <!-- Assets -->
    <section>
      <div class="section-head">
        <h2>Assets</h2>
        <label v-if="canEdit" class="button">
          Upload images
          <input type="file" multiple :accept="ACCEPTED_IMAGES" :disabled="busy" data-testid="asset-input" @change="addAssets" />
        </label>
      </div>
      <p v-if="assets.length === 0" class="empty" data-testid="no-assets">No assets yet.</p>
      <ul v-else class="assets" data-testid="assets">
        <li v-for="asset in assets" :key="asset.id">
          <AuthedImage :path="assetContentPath(project.id, asset.id)" :alt="asset.filename" />
          <span class="filename" :title="asset.filename">{{ asset.filename }}</span>
          <button v-if="canEdit" type="button" :disabled="busy" data-testid="asset-remove" @click="deleteAsset(asset)">
            Remove
          </button>
        </li>
      </ul>
    </section>
  </template>
</template>
