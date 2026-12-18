<script setup lang="ts">
// Third page: one project.
//
//   title, image   live in the Catalogue. Whoever may edit the project (a manager of the
//                  organisation, its curators, its creator while a member, an admin) may change
//                  them; the controls follow project.canEditDetails.
//   description    lives in this tool. Anyone who may edit the project may change it.
//   assets         live in this tool. Anyone who may edit the project may add and remove them.
//                  An asset comes from the user's computer or from the UNICHE Repository, and one
//                  that came from the computer can be exported there. All of that happens in
//                  popups; the page itself only shows the list and two icons per asset.
//   publication    lives in this tool. Managers of the organisation and admins only
//                  (project.canPublish); never a member, even the creator, or a curator.
//
// Hiding a control is a courtesy. The backend checks every request again, and a refusal shows up
// here as a message.
import { computed, onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'
import AuthedImage from '../components/AuthedImage.vue'
import ErrorNotice from '../components/ErrorNotice.vue'
import AddAssetDialog from '../components/AddAssetDialog.vue'
import {
  ACCEPTED_IMAGES,
  assetPreviewPath,
  listAssetKinds,
  listAssets,
  removeAsset,
  type Asset,
  type AssetKind,
} from '../api/assets'
import { webLink } from '../platform/repository/api'
import { LICENSES, labelOf, sourceLabel } from '../platform/repository/options'
import RepositoryExportDialog from '../platform/repository/RepositoryExportDialog.vue'
import RepositoryInfoDialog from '../platform/repository/RepositoryInfoDialog.vue'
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
const kinds = ref<AssetKind[]>([])
const loadError = ref<unknown>(null)
// The last failed change, whatever it was; shown above the page content.
const actionError = ref<unknown>(null)
const busy = ref(false)

const canEdit = computed(() => project.value !== null && !project.value.readOnly)
// Title and image. `?? canManage` keeps the page right against a backend from before canEditDetails.
const canEditDetails = computed(() => canEdit.value && (project.value!.canEditDetails ?? project.value!.canManage))
const canPublish = computed(() => canEdit.value && (project.value!.canPublish ?? project.value!.canManage))

async function load() {
  loadError.value = null
  try {
    const loaded = await getProject(props.projectId)
    // The organisation is decoration (breadcrumb); the page works without it.
    ;[organisation.value, assets.value, kinds.value] = await Promise.all([
      getOrganisation(loaded.orgId).catch(() => null),
      listAssets(props.projectId),
      listAssetKinds(),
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

// Which popup is open, and for which asset. One at a time.
const adding = ref(false)
const showingInfo = ref<Asset | null>(null)
const exporting = ref<Asset | null>(null)

const kindOf = (asset: Asset) => kinds.value.find((k) => k.name === asset.kind)

/** After a popup added, imported or exported something: close it and show the list as it is now. */
async function assetsChanged() {
  adding.value = false
  exporting.value = null
  await change(async () => {
    assets.value = await listAssets(props.projectId)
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
        <button v-if="canEditDetails" type="button" data-testid="title-edit" @click="editingTitle = true">Rename</button>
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
      <button v-if="canPublish" type="button" :disabled="busy" data-testid="publication-toggle" @click="togglePublished">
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
      <div v-if="canEditDetails" class="actions">
        <label class="button">
          {{ project.hasImage ? 'Replace image' : 'Upload image' }}
          <input type="file" :accept="ACCEPTED_IMAGES" :disabled="busy" data-testid="project-image-input" @change="replaceImage" />
        </label>
        <button v-if="project.hasImage" type="button" :disabled="busy" data-testid="project-image-remove" @click="deleteImage">
          Remove image
        </button>
      </div>
      <p v-else-if="canEdit" class="hint">You cannot change the title or the image of this project.</p>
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
        <button v-if="canEdit" type="button" :disabled="busy" data-testid="asset-add" @click="adding = true">Upload asset</button>
      </div>
      <p v-if="assets.length === 0" class="empty" data-testid="no-assets">No assets yet.</p>
      <ul v-else class="assets" data-testid="assets">
        <li v-for="asset in assets" :key="asset.id" :data-kind="asset.kind" :data-linked="asset.repository ? asset.repository.direction : 'no'">
          <AuthedImage :path="assetPreviewPath(project.id, asset)" :alt="asset.filename" />
          <span class="filename" :title="asset.filename">
            <span v-if="asset.kind !== 'image'" class="badge muted">{{ kindOf(asset)?.label ?? asset.kind }}</span>
            {{ asset.filename }}
          </span>
          <!-- Attribution travels with a copy: shown here as it is in the public view. -->
          <span v-if="asset.repository" class="attribution" data-testid="asset-attribution">
            <template v-if="asset.repository.attribution.creators">{{ asset.repository.attribution.creators }} · </template>
            <a v-if="webLink(asset.repository.attribution.license)" :href="webLink(asset.repository.attribution.license)!" target="_blank" rel="noopener">{{ labelOf(LICENSES, asset.repository.attribution.license) }}</a>
            <template v-else>{{ sourceLabel(asset.repository.attribution.source) }}</template>
          </span>
          <div class="asset-actions">
            <!-- Linked to the Repository: its details. Not linked: the way to put it there. -->
            <button
              v-if="asset.repository"
              type="button"
              class="icon-button"
              title="Repository info"
              aria-label="Repository info"
              data-testid="asset-repository-info"
              @click="showingInfo = asset"
            >
              <svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="9" /><path d="M12 11v6M12 7.5v.5" /></svg>
            </button>
            <button
              v-else-if="canEdit"
              type="button"
              class="icon-button"
              title="Export to UNICHE Repository"
              aria-label="Export to UNICHE Repository"
              data-testid="asset-export"
              :disabled="busy"
              @click="exporting = asset"
            >
              <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 16V4M7 9l5-5 5 5M5 20h14" /></svg>
            </button>
            <button
              v-if="canEdit"
              type="button"
              :disabled="busy"
              :title="asset.repository ? 'Removes the copy from this project. The asset at the UNICHE Repository is not deleted.' : undefined"
              data-testid="asset-remove"
              @click="deleteAsset(asset)"
            >
              Remove
            </button>
          </div>
        </li>
      </ul>
    </section>

    <!-- Popups. Each is created when opened and removed when closed, so it always starts fresh. -->
    <AddAssetDialog v-if="adding" :project-id="project.id" :kinds="kinds" @close="adding = false" @added="assetsChanged" />
    <RepositoryInfoDialog
      v-if="showingInfo && showingInfo.repository"
      :project-id="project.id"
      :asset-id="showingInfo.id"
      :preview-path="assetPreviewPath(project.id, showingInfo)"
      :name="showingInfo.filename"
      :link="showingInfo.repository"
      @close="showingInfo = null"
    />
    <RepositoryExportDialog
      v-if="exporting"
      :project-id="project.id"
      :asset-id="exporting.id"
      :preview-path="assetPreviewPath(project.id, exporting)"
      :name="exporting.filename"
      :repository-type="kindOf(exporting)?.repositoryType ?? exporting.kind"
      :type-label="kindOf(exporting)?.label ?? exporting.kind"
      @close="exporting = null"
      @exported="assetsChanged"
    />
  </template>
</template>
