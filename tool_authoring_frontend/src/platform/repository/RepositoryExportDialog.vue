<script setup lang="ts">
// Popup: export an asset of the project to the UNICHE Repository. Left the asset, right every
// metadata field the Repository accepts.
//
// Exporting creates a real asset in the shared Repository and cannot be undone from the tool:
// removing the asset from the project later leaves the Repository's copy where it is. The popup
// says so, and visibility starts as private.
import { reactive, ref } from 'vue'
import AuthedImage from '../../components/AuthedImage.vue'
import ErrorNotice from '../../components/ErrorNotice.vue'
import ModalDialog from '../../components/ModalDialog.vue'
import { exportToRepository } from './api'
import { emptyDraft, toMetadata } from './metadata'
import RepositoryMetadataForm from './RepositoryMetadataForm.vue'

const props = defineProps<{
  projectId: string
  assetId: string
  previewPath: string
  /** The file name; the title starts as it, to be corrected. */
  name: string
  /** The Repository type of the asset's kind, and its label. */
  repositoryType: string
  typeLabel: string
}>()
const emit = defineEmits<{ close: []; exported: [] }>()

const draft = reactive(emptyDraft(props.repositoryType, props.name.replace(/\.[A-Za-z0-9]+$/, '')))
const visibility = ref<'private' | 'public'>('private')
const busy = ref(false)
const error = ref<unknown>(null)

const hasTitle = () => draft.titles.some((t) => t.value.trim())

async function submit() {
  busy.value = true
  error.value = null
  try {
    await exportToRepository(props.projectId, props.assetId, toMetadata(draft), visibility.value)
    emit('exported')
  } catch (e) {
    // Pressing Export again is safe: the backend repeats the same request and the Repository
    // answers with the asset it already made, if it made one.
    error.value = e
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <ModalDialog title="Export to UNICHE Repository" wide @close="$emit('close')">
    <form id="repository-export" class="split" data-testid="repository-export" @submit.prevent="submit">
      <AuthedImage :path="previewPath" :alt="name" class="split-image" />
      <div class="form-column">
        <RepositoryMetadataForm :draft="draft" :type-label="typeLabel" />
        <fieldset>
          <legend>Visibility</legend>
          <label class="choice">
            <input v-model="visibility" type="radio" value="private" data-testid="export-private" />
            Private <small>(only you can see it at the Repository)</small>
          </label>
          <label class="choice">
            <input v-model="visibility" type="radio" value="public" data-testid="export-public" />
            Public <small>(every UNICHE user and tool can find and use it)</small>
          </label>
        </fieldset>
        <p class="notice">
          An export cannot be undone from this tool. Removing the asset from the project later does not delete it at the
          Repository.
        </p>
        <ErrorNotice v-if="error" :error="error" @retry="submit" />
      </div>
    </form>
    <template #footer>
      <button type="button" @click="$emit('close')">Cancel</button>
      <button type="submit" form="repository-export" class="primary" :disabled="busy || !hasTitle()" data-testid="export-submit">
        {{ busy ? 'Exporting…' : 'Export' }}
      </button>
    </template>
  </ModalDialog>
</template>
