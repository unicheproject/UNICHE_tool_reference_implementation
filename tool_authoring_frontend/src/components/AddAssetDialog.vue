<script setup lang="ts">
// Popup behind "Add asset". First a choice of where the asset comes from, then one of two paths:
//
//   upload   a file from the user's computer. For a kind that cannot be shown as it is (a 3D
//            model) a thumbnail image is required as well; the tool does not generate one.
//   search   the UNICHE Repository (platform/repository/RepositorySearch.vue).
//
// An upload closes the popup. A search stays open after an import, so that several results can be
// imported in a row; the page reloads its list after each one (`added`), and the popup closes when
// the user is done.
//
// This file is tool code: it knows how this tool uploads. The search inside it is platform code.
import { computed, ref } from 'vue'
import ErrorNotice from './ErrorNotice.vue'
import ModalDialog from './ModalDialog.vue'
import { ACCEPTED_IMAGES, uploadAsset, type AssetKind } from '../api/assets'
import RepositorySearch from '../platform/repository/RepositorySearch.vue'

const props = defineProps<{
  projectId: string
  /** The kinds this page lets the user add, from the backend's list. */
  kinds: AssetKind[]
}>()
const emit = defineEmits<{ close: []; added: [] }>()

// How many results were imported in this popup; the footer then says "Done" instead of "Cancel".
const imported = ref(0)

const step = ref<'choose' | 'upload' | 'search'>('choose')

// --- upload ---

const kindName = ref(props.kinds[0]?.name ?? 'image')
const kind = computed(() => props.kinds.find((k) => k.name === kindName.value) ?? props.kinds[0])
const files = ref<File[]>([])
const thumbnail = ref<File | null>(null)
const busy = ref(false)
const error = ref<unknown>(null)

const megabytes = (bytes: number) => Math.floor(bytes / (1024 * 1024))
// Several images at once are fine; a model comes with its own thumbnail, so one at a time.
const many = computed(() => !kind.value?.requiresThumbnail)
const ready = computed(() => files.value.length > 0 && (!kind.value?.requiresThumbnail || thumbnail.value !== null))

function pick(event: Event, target: 'files' | 'thumbnail') {
  const chosen = Array.from((event.target as HTMLInputElement).files ?? [])
  if (target === 'files') files.value = chosen
  else thumbnail.value = chosen[0] ?? null
}

function changeKind() {
  files.value = []
  thumbnail.value = null
}

async function upload() {
  busy.value = true
  error.value = null
  let added = false
  try {
    // One after the other: a refusal (wrong type, limit reached) stops the rest and is shown.
    for (const file of files.value) {
      await uploadAsset(props.projectId, kindName.value, file, thumbnail.value ?? undefined)
      added = true
    }
    emit('added')
    emit('close')
  } catch (e) {
    error.value = e
    // Some files may have made it before the failure; the page should show them.
    if (added) emit('added')
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <ModalDialog :title="step === 'search' ? 'Search in UNICHE Repository' : 'Add asset'" :wide="step === 'search'" @close="emit('close')">
    <div v-if="step === 'choose'" class="choices" data-testid="add-asset-choice">
      <button type="button" class="choice-card" autofocus data-testid="add-from-computer" @click="step = 'upload'">
        <strong>Upload from your computer</strong>
        <span class="hint">A file you have.</span>
      </button>
      <button type="button" class="choice-card" data-testid="add-from-repository" @click="step = 'search'">
        <strong>Search in UNICHE Repository</strong>
        <span class="hint">An asset already stored on the platform. A copy is added to this project.</span>
      </button>
    </div>

    <form v-else-if="step === 'upload'" id="asset-upload" data-testid="asset-upload" @submit.prevent="upload">
      <label v-if="kinds.length > 1">
        Kind
        <select v-model="kindName" data-testid="asset-kind" @change="changeKind">
          <option v-for="k in kinds" :key="k.name" :value="k.name">{{ k.label }}</option>
        </select>
      </label>
      <!-- The key resets the file inputs when the kind changes. -->
      <div v-if="kind" :key="kind.name">
        <label>
          File <small>({{ kind.extensions.join(', ') }}; up to {{ megabytes(kind.maxBytes) }} MB)</small>
          <input type="file" :multiple="many" :accept="kind.extensions.join(',')" data-testid="asset-input" @change="pick($event, 'files')" />
        </label>
        <label v-if="kind.requiresThumbnail">
          Thumbnail image <small>(required: it is what shows the {{ kind.label.toLowerCase() }} in lists and to the public)</small>
          <input type="file" :accept="ACCEPTED_IMAGES" data-testid="asset-thumbnail-input" @change="pick($event, 'thumbnail')" />
        </label>
      </div>
      <ErrorNotice v-if="error" :error="error" @retry="upload" />
    </form>

    <RepositorySearch v-else :project-id="projectId" :kinds="kinds" @imported="imported++; emit('added')" />

    <template #footer>
      <button v-if="step !== 'choose' && !imported" type="button" data-testid="add-asset-back" @click="step = 'choose'">Back</button>
      <button type="button" data-testid="add-asset-cancel" @click="emit('close')">{{ imported ? 'Done' : 'Cancel' }}</button>
      <button v-if="step === 'upload'" type="submit" form="asset-upload" class="primary" :disabled="busy || !ready" data-testid="asset-upload-submit">
        {{ busy ? 'Uploading…' : 'Upload' }}
      </button>
    </template>
  </ModalDialog>
</template>
