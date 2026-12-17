<script setup lang="ts">
// Popup: where a linked asset came from, who made it and what may be done with it. Left the
// asset, right two clearly separate sources of information:
//
//   In this project               the attribution the tool saved when the copy was imported (or
//                                 the export made). Always there, without asking anybody; it is
//                                 what the public view shows.
//   At the UNICHE Repository now  the record as the Repository describes it at this moment, read
//                                 when the popup opens. It can fail, or the asset can be gone;
//                                 the saved attribution above is then still shown, and the popup
//                                 says which part could not be refreshed.
//
// Nothing is filled in where a record is silent: a missing creator or licence says "not recorded".
//
// It is read-only. Editing the metadata (which creates a new version at the Repository) is
// planned for assets the user owns, and waits for the Repository's ownership rules; see
// docs/repository_integration.
import { onMounted, ref, useId } from 'vue'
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
    assetId: string
    direction: 'imported' | 'exported'
    linkedAt: string
    linkedByYou: boolean
    attribution: { title: string | null; creators: string | null; license: string | null; source: string | null; url: string | null }
  }
}>()
defineEmits<{ close: [] }>()

const ids = { saved: useId(), live: useId() }
const info = ref<RepositoryInfo | null>(null)
const loading = ref(false)
const error = ref<unknown>(null)

async function load() {
  error.value = null
  loading.value = true
  try {
    info.value = await getRepositoryInfo(props.projectId, props.assetId)
  } catch (e) {
    error.value = e
  } finally {
    loading.value = false
  }
}
onMounted(load)

const when = (iso: string) => new Date(iso).toLocaleDateString(undefined, { dateStyle: 'medium' })
const visibilityLabel = (v: string | null) => (v === 'public' ? 'Public' : v === 'private' ? 'Private' : 'Not stated')
</script>

<template>
  <ModalDialog :title="link.attribution.title ?? name" wide @close="$emit('close')">
    <div class="split" data-testid="repository-info">
      <AuthedImage :path="previewPath" :alt="`Preview of ${link.attribution.title ?? name}`" class="split-image" />
      <div class="info-column">
        <section class="info-section" :aria-labelledby="ids.saved">
          <h3 :id="ids.saved">Attribution saved in this project</h3>
          <p class="hint" data-testid="repository-link">
            {{ link.direction === 'imported' ? 'Imported from' : 'Exported to' }} the UNICHE Repository on
            {{ when(link.linkedAt) }}{{ link.linkedByYou ? ' by you' : '' }}. The local copy keeps this information, and
            the public view shows it.
          </p>
          <dl class="metadata" data-testid="saved-attribution">
            <dt>Title</dt>
            <dd>{{ link.attribution.title ?? 'Not recorded' }}</dd>
            <dt>Creators</dt>
            <dd :class="{ hint: !link.attribution.creators }">{{ link.attribution.creators ?? 'Not recorded' }}</dd>
            <dt>Source</dt>
            <dd>
              {{ sourceLabel(link.attribution.source) || 'Not recorded' }}
              <template v-if="webLink(link.attribution.url)">
                · <a :href="webLink(link.attribution.url)!" target="_blank" rel="noopener">View the original record</a>
              </template>
            </dd>
            <dt>License</dt>
            <dd :class="{ hint: !link.attribution.license }">
              <a v-if="webLink(link.attribution.license)" :href="webLink(link.attribution.license)!" target="_blank" rel="noopener">
                {{ labelOf(LICENSES, link.attribution.license) }}
              </a>
              <template v-else>Not recorded</template>
            </dd>
          </dl>
        </section>

        <section class="info-section" :aria-labelledby="ids.live">
          <h3 :id="ids.live">Current record at the UNICHE Repository</h3>

          <p v-if="loading" class="loading" data-testid="repository-loading">Checking the UNICHE Repository…</p>
          <template v-else-if="error">
            <p class="hint" data-testid="repository-refresh-failed">
              The current record could not be loaded, so it may differ from the attribution above.
            </p>
            <ErrorNotice :error="error" @retry="load" />
          </template>

          <!-- Gone from the Repository: the copy stays, with what was recorded when it was made. -->
          <p v-else-if="info && !info.available" class="notice" data-testid="repository-unavailable">
            The UNICHE Repository no longer shows this asset to you; it may have been removed or made private. The copy in
            this project and its saved attribution are not affected.
          </p>

          <template v-else-if="info">
            <p v-if="info.newerVersion" class="notice" data-testid="repository-newer">
              The Repository holds a newer version of this record than the one this copy was taken from. The copy is not
              updated automatically.
            </p>
            <p class="hint" data-testid="repository-facts">
              Source: {{ sourceLabel(info.source) || 'not stated' }} · Visibility: {{ visibilityLabel(info.visibility) }}
              <template v-if="info.readOnly"> · Changes not allowed by the license</template>
              <template v-if="info.ownedByYou"> · Created by you</template>
            </p>
            <RepositoryMetadataView v-if="info.metadata" :metadata="info.metadata" />
            <p v-if="!info.metadata?.rights?.license && !info.metadata?.rights?.copyrightStatement" class="hint">
              The record states no license or copyright.
            </p>
            <p v-for="external in (info.externalIds ?? []).filter((e) => webLink(e.url))" :key="external.identifier">
              <a :href="webLink(external.url)!" target="_blank" rel="noopener">View the record at {{ sourceLabel(external.provider) }}</a>
            </p>
          </template>

          <p class="hint">Repository ID <code class="identifier">{{ link.assetId }}</code></p>
        </section>
      </div>
    </div>
    <template #footer>
      <button type="button" autofocus data-testid="repository-info-close" @click="$emit('close')">Close</button>
    </template>
  </ModalDialog>
</template>
