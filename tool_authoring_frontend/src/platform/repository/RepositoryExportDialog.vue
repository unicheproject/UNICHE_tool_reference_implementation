<script setup lang="ts">
// Popup: export an asset of the project to the UNICHE Repository. Left the asset, right what the
// user decides: the metadata (RepositoryMetadataForm) and who will be able to see it.
//
// Exporting creates a real asset in the shared Repository and cannot be undone from the tool:
// removing the asset from the project later leaves the Repository's copy where it is, and editing
// it is not possible yet. The popup says so, and visibility starts as private.
//
// Three states:
//   form      a new export. The primary button names what will happen ("Export as private").
//   unfinished an export of this asset was started earlier and did not finish (`pending`). It may
//             already have created the asset at the Repository, so the only safe action is to
//             finish it with the values it was started with; the backend refuses anything else.
//             The popup shows those values instead of the form. A failure during a first attempt
//             leads here too, once the page has reloaded the asset (`changed`).
//   done      what the Repository answered: the title and visibility it recorded, with the way to
//             its details. Nothing is shown as saved before that answer.
import { computed, nextTick, reactive, ref } from 'vue'
import AuthedImage from '../../components/AuthedImage.vue'
import ErrorNotice from '../../components/ErrorNotice.vue'
import ModalDialog from '../../components/ModalDialog.vue'
import { ApiError } from '../http'
import { exportToRepository, resumeExport, type ExportResult, type PendingExport, type Visibility } from './api'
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
  /** An unfinished export of this asset, if there is one. */
  pending: PendingExport | null
}>()
const emit = defineEmits<{
  close: []
  /** The export finished; the page should show the asset as linked. The popup stays open. */
  exported: [result: ExportResult]
  /** Something may have changed at the backend (an export was started); reload the asset. */
  changed: []
  /** The user wants the Repository details of the exported asset. */
  showInfo: []
}>()

const draft = reactive(emptyDraft(props.repositoryType, props.name.replace(/\.[A-Za-z0-9]+$/, '')))
const visibility = ref<Visibility>('private')
const busy = ref(false)
const error = ref<unknown>(null)
const titleError = ref<string | null>(null)
const result = ref<ExportResult | null>(null)
const closeButton = ref<HTMLButtonElement | null>(null)
const outcome = ref<HTMLElement | null>(null)

const VISIBILITY = {
  private: 'Private',
  public: 'Public',
} as const

const primaryLabel = computed(() => {
  if (busy.value) return 'Exporting…'
  if (props.pending) return 'Finish export'
  return visibility.value === 'public' ? 'Export as public' : 'Export as private'
})

const when = (iso: string) => new Date(iso).toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' })

async function submit() {
  if (busy.value) return
  if (!props.pending && !draft.titles.some((t) => t.value.trim())) {
    titleError.value = 'Enter a title. It is how the asset is found and attributed at the Repository.'
    document.querySelector<HTMLInputElement>('[data-testid="export-title"]')?.focus()
    return
  }
  titleError.value = null
  busy.value = true
  error.value = null
  try {
    result.value = props.pending
      ? await resumeExport(props.projectId, props.assetId)
      : await exportToRepository(props.projectId, props.assetId, toMetadata(draft), visibility.value)
    emit('exported', result.value)
    // The form, and the button that had the focus, are gone: continue from the outcome.
    await nextTick()
    closeButton.value?.focus()
  } catch (e) {
    error.value = e
    // A refusal of the values themselves (400) is for the user to correct in the form. Anything
    // else may have left an unfinished export behind: the page reloads the asset, and this popup
    // then offers to finish that export instead of starting another.
    if (!(e instanceof ApiError) || e.status !== 400) emit('changed')
    await nextTick()
    outcome.value?.scrollIntoView({ block: 'nearest' })
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <ModalDialog title="Export to UNICHE Repository" wide :closable="!busy" @close="$emit('close')">
    <!-- Done: only what the Repository answered. -->
    <section v-if="result" class="export-done" data-testid="export-done">
      <p class="success" role="status">
        <span aria-hidden="true">✓ </span>
        <strong>{{ result.resumed ? 'The earlier export was finished.' : 'Exported to the UNICHE Repository.' }}</strong>
      </p>
      <dl class="metadata">
        <dt>Title</dt>
        <dd data-testid="export-done-title">{{ result.asset.repository?.attribution.title ?? 'Not recorded' }}</dd>
        <dt>Visibility</dt>
        <dd data-testid="export-done-visibility">{{ VISIBILITY[result.visibility] ?? result.visibility }}</dd>
        <dt>Local asset</dt>
        <dd>{{ name }}</dd>
        <dt>Repository ID</dt>
        <dd><code class="identifier">{{ result.asset.repository?.assetId }}</code></dd>
      </dl>
      <p class="hint">The asset in this project is now linked to this Repository record.</p>
    </section>

    <form v-else id="repository-export" class="split" data-testid="repository-export" novalidate @submit.prevent="submit">
      <figure class="split-figure">
        <AuthedImage :path="previewPath" :alt="`Preview of ${name}`" class="split-image" />
        <figcaption class="hint">Local asset: <span class="filename-inline">{{ name }}</span></figcaption>
      </figure>
      <div class="form-column">
        <p class="export-summary">
          A copy of this {{ typeLabel.toLowerCase() }} will be added to the <strong>UNICHE Repository</strong>, the
          platform's shared asset store. It cannot be deleted or edited from this tool afterwards.
        </p>

        <!-- The outcome of the last attempt, above the form so that it is seen without scrolling. -->
        <div ref="outcome">
          <p v-if="busy" class="loading" role="status" data-testid="export-progress">
            Sending the file to the UNICHE Repository. Large files can take a minute; keep this window open.
          </p>
          <ErrorNotice v-if="error && !busy" :error="error" :offer-retry="!pending" @retry="submit" />
        </div>

        <!-- Unfinished: show what it was started with; nothing can be changed. -->
        <template v-if="pending">
          <div class="notice" data-testid="export-pending">
            <p>
              <strong>An export of this asset started on {{ when(pending.startedAt) }} did not finish.</strong>
              It may already have created the asset at the Repository. To avoid a duplicate, it can only be finished with
              the values it was started with:
            </p>
            <dl class="metadata">
              <dt>Title</dt>
              <dd data-testid="export-pending-title">{{ pending.title }}</dd>
              <dt>Visibility</dt>
              <dd data-testid="export-pending-visibility">{{ VISIBILITY[pending.visibility] ?? pending.visibility }}</dd>
            </dl>
          </div>
        </template>

        <template v-else>
          <fieldset class="visibility">
            <legend>Who can see it at the Repository</legend>
            <label class="choice">
              <input v-model="visibility" type="radio" value="private" data-testid="export-private" />
              <span>Private <small>Not listed in Repository searches; someone who has its Repository ID may still open it. Use it for tests and work in progress.</small></span>
            </label>
            <label class="choice">
              <input v-model="visibility" type="radio" value="public" data-testid="export-public" />
              <span>Public <small>Every UNICHE user and tool can find and use it.</small></span>
            </label>
          </fieldset>
          <RepositoryMetadataForm :draft="draft" :type-label="typeLabel" :title-error="titleError" />
        </template>

      </div>
    </form>

    <template #footer>
      <template v-if="result">
        <button type="button" data-testid="export-show-info" @click="$emit('showInfo')">Show Repository details</button>
        <button ref="closeButton" type="button" class="primary" data-testid="export-close" @click="$emit('close')">Close</button>
      </template>
      <template v-else>
        <button type="button" :disabled="busy" @click="$emit('close')">Cancel</button>
        <button type="submit" form="repository-export" class="primary" :disabled="busy" :autofocus="!!pending" data-testid="export-submit">
          {{ primaryLabel }}
        </button>
      </template>
    </template>
  </ModalDialog>
</template>
