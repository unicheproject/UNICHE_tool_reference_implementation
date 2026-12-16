<script setup lang="ts">
// Search the UNICHE Repository and import one of the results into a project.
//
// This is the reusable part: it knows a project id and which kinds of asset to offer, and tells
// its parent when an import happened. It can sit in any popup or page of any tool.
//
//   kinds   the kinds to search for. With one, there is no selector and every search is for that
//           kind. Pass [image] today, [model3d] or both tomorrow; nothing else changes.
import { ref } from 'vue'
import AuthedImage from '../../components/AuthedImage.vue'
import ErrorNotice from '../../components/ErrorNotice.vue'
import {
  importFromRepository,
  repositoryPreviewPath,
  searchRepository,
  webLink,
  type RepositorySearchResult,
} from './api'
import { LICENSES, labelOf, sourceLabel } from './options'

const props = defineProps<{
  projectId: string
  kinds: { name: string; label: string }[]
}>()
const emit = defineEmits<{ imported: [] }>()

const query = ref('')
const kind = ref(props.kinds[0]?.name ?? 'image')
// null until the first search: "nothing searched yet" is not "nothing found".
const results = ref<RepositorySearchResult[] | null>(null)
const searched = ref('')
const nextCursor = ref<string | null>(null)
const busy = ref(false)
const error = ref<unknown>(null)

async function search(more = false) {
  const text = more ? searched.value : query.value.trim()
  if (!text || busy.value) return
  busy.value = true
  error.value = null
  try {
    const page = await searchRepository(props.projectId, text, kind.value, more ? (nextCursor.value ?? undefined) : undefined)
    results.value = more ? [...(results.value ?? []), ...page.items] : page.items
    nextCursor.value = page.nextCursor
    searched.value = text
  } catch (e) {
    error.value = e
  } finally {
    busy.value = false
  }
}

async function importResult(result: RepositorySearchResult) {
  busy.value = true
  error.value = null
  try {
    await importFromRepository(props.projectId, result.id)
    emit('imported')
  } catch (e) {
    // The failure stays here, next to the results, so the user can pick another one.
    error.value = e
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <form class="search-bar" @submit.prevent="search()">
    <select v-if="kinds.length > 1" v-model="kind" aria-label="Kind of asset" data-testid="repository-kind">
      <option v-for="k in kinds" :key="k.name" :value="k.name">{{ k.label }}</option>
    </select>
    <input
      v-model="query"
      type="search"
      maxlength="200"
      placeholder="Title or creator"
      aria-label="Search the UNICHE Repository"
      data-testid="repository-query"
    />
    <button type="submit" class="primary" :disabled="busy || !query.trim()" data-testid="repository-search">Search</button>
  </form>

  <ErrorNotice v-if="error" :error="error" @retry="search()" />

  <p v-if="results === null" class="hint">Search the UNICHE Repository by title or creator, then import an asset into this project.</p>
  <p v-else-if="results.length === 0" class="empty" data-testid="repository-empty">No assets found for “{{ searched }}”.</p>
  <ul v-else class="results" data-testid="repository-results">
    <li v-for="result in results" :key="result.id">
      <AuthedImage v-if="result.hasPreview" :path="repositoryPreviewPath(projectId, result.id)" :alt="result.title" />
      <span v-else class="image-missing">No preview</span>
      <div class="result-text">
        <strong>{{ result.title }}</strong>
        <span v-if="result.creators">{{ result.creators }}</span>
        <span class="hint">
          {{ sourceLabel(result.source) }}
          <template v-if="result.license">
            ·
            <a v-if="webLink(result.license)" :href="webLink(result.license)!" target="_blank" rel="noopener">{{ labelOf(LICENSES, result.license) }}</a>
          </template>
        </span>
      </div>
      <span v-if="result.blocked" class="hint" data-testid="repository-blocked">{{ result.blocked }}</span>
      <button v-else type="button" :disabled="busy" data-testid="repository-import" @click="importResult(result)">Import</button>
    </li>
  </ul>
  <button v-if="nextCursor" type="button" :disabled="busy" @click="search(true)">Load more</button>
</template>
