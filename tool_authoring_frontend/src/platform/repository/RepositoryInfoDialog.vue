<script setup lang="ts">
// Popup: what the UNICHE Repository says about a linked asset, read at the moment it opens.
// Left the asset, right its metadata.
//
// It is read-only. Editing the metadata (which creates a new version at the Repository) is
// planned for assets the user owns, and waits for the Repository's ownership rules; see
// docs/repository_integration.
import { onMounted, ref } from 'vue'
import AuthedImage from '../../components/AuthedImage.vue'
import ErrorNotice from '../../components/ErrorNotice.vue'
import ModalDialog from '../../components/ModalDialog.vue'
import { getRepositoryInfo, webLink, type RepositoryInfo } from './api'
import { LICENSES, labelOf, sourceLabel } from './options'
import RepositoryMetadataView from './RepositoryMetadataView.vue'

const props = defineProps<{
  projectId: string
  assetId: string
  /** API path of the image that shows the asset (the asset itself, or its thumbnail). */
  previewPath: string
  name: string
  /** What the tool recorded when the link was made. Shown even if the Repository cannot be asked. */
  link: {
    direction: 'imported' | 'exported'
    linkedAt: string
    linkedByYou: boolean
    attribution: { title: string | null; creators: string | null; license: string | null; source: string | null; url: string | null }
  }
}>()
defineEmits<{ close: [] }>()

const info = ref<RepositoryInfo | null>(null)
const error = ref<unknown>(null)

async function load() {
  error.value = null
  try {
    info.value = await getRepositoryInfo(props.projectId, props.assetId)
  } catch (e) {
    error.value = e
  }
}
onMounted(load)

const when = (iso: string) => new Date(iso).toLocaleDateString()
</script>

<template>
  <ModalDialog title="UNICHE Repository" wide @close="$emit('close')">
    <div class="split" data-testid="repository-info">
      <AuthedImage :path="previewPath" :alt="name" class="split-image" />
      <div>
        <p data-testid="repository-link">
          {{ link.direction === 'imported' ? 'Imported from' : 'Exported to' }} the UNICHE Repository on
          {{ when(link.linkedAt) }}{{ link.linkedByYou ? ' by you' : '' }}.
        </p>

        <ErrorNotice v-if="error" :error="error" @retry="load" />
        <p v-else-if="!info" class="loading">Asking the UNICHE Repository…</p>

        <!-- Gone from the Repository: the copy stays, with what was recorded when it was made. -->
        <template v-else-if="!info.available">
          <p class="notice" data-testid="repository-unavailable">
            This asset is no longer available at the UNICHE Repository. The copy in this project is not affected.
          </p>
          <dl class="metadata">
            <dt>Title</dt>
            <dd>{{ link.attribution.title }}</dd>
            <template v-if="link.attribution.creators">
              <dt>Creators</dt>
              <dd>{{ link.attribution.creators }}</dd>
            </template>
            <template v-if="link.attribution.license">
              <dt>License</dt>
              <dd>{{ labelOf(LICENSES, link.attribution.license) }}</dd>
            </template>
          </dl>
        </template>

        <template v-else>
          <p v-if="info.newerVersion" class="notice" data-testid="repository-newer">
            The Repository holds a newer version of this asset than the one this copy was taken from.
          </p>
          <p class="hint">
            <span class="badge">{{ sourceLabel(info.source) }}</span>
            <span class="badge muted">{{ info.visibility }}</span>
            <span v-if="info.readOnly" class="badge muted">read-only by licence</span>
            <span v-if="info.ownedByYou" class="badge muted">yours</span>
          </p>
          <RepositoryMetadataView v-if="info.metadata" :metadata="info.metadata" />
          <p v-for="external in (info.externalIds ?? []).filter((e) => webLink(e.url))" :key="external.identifier">
            <a :href="webLink(external.url)!" target="_blank" rel="noopener">View the record at {{ sourceLabel(external.provider) }}</a>
          </p>
          <p class="hint">Repository asset <code>{{ info.assetId }}</code></p>
        </template>
      </div>
    </div>
    <template #footer>
      <button type="button" data-testid="repository-info-close" @click="$emit('close')">Close</button>
    </template>
  </ModalDialog>
</template>
