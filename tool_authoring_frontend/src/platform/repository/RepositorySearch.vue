<script setup lang="ts">
// Search the UNICHE Repository and import results into a project.
//
// This is the reusable part: it knows a project id and which kinds of asset to offer, and tells
// its parent each time an import happened. It can sit in any popup or page of any tool.
//
//   kinds   the kinds to search for. With one, there is no selector and every search is for that
//           kind. Pass [image] today, [model3d] or both tomorrow; nothing else changes.
//
// Each result answers three questions on its own: is this the item (preview, title, creator,
// source, licence), can it be imported (the button), and if not, why (a sentence in its place).
// An import keeps the search, its results and the scroll position, so several items can be
// imported one after the other; the result then says under which name it was added.
import { computed, nextTick, onMounted, ref } from 'vue'
import AuthedImage from '../../components/AuthedImage.vue'
import ErrorNotice from '../../components/ErrorNotice.vue'
import {
  importFromRepository,
  repositoryPreviewPath,
  searchRepository,
  webLink,
  type LinkedAsset,
  type RepositorySearchResult,
} from './api'
import { LICENSES, labelOf, sourceLabel } from './options'

const props = defineProps<{
  projectId: string
  kinds: { name: string; label: string }[]
}>()
const emit = defineEmits<{ imported: [asset: LinkedAsset] }>()

const query = ref('')
const kind = ref(props.kinds[0]?.name ?? 'image')
// null until the first search: "nothing searched yet" is not "nothing found".
const results = ref<RepositorySearchResult[] | null>(null)
const searched = ref('')
const nextCursor = ref<string | null>(null)
const searching = ref(false)
const searchError = ref<unknown>(null)

// Per result: the import in flight, what it became, or why it failed. Kept next to the result.
const importing = ref<string | null>(null)
const added = ref<Record<string, string>>({})
const importErrors = ref<Record<string, unknown>>({})

// One polite live region says what changed, for people who cannot see the list change.
const announcement = ref('')

const input = ref<HTMLInputElement | null>(null)
onMounted(() => input.value?.focus())

const kindLabel = computed(() => props.kinds.find((k) => k.name === kind.value)?.label.toLowerCase() ?? 'asset')

async function search(more = false) {
  const text = more ? searched.value : query.value.trim()
  if (!text || searching.value) return
  searching.value = true
  searchError.value = null
  announcement.value = 'Searching the UNICHE Repository…'
  try {
    const page = await searchRepository(props.projectId, text, kind.value, more ? (nextCursor.value ?? undefined) : undefined)
    results.value = more ? [...(results.value ?? []), ...page.items] : page.items
    nextCursor.value = page.nextCursor
    searched.value = text
    if (!more) importErrors.value = {}
    const count = results.value.length
    announcement.value = count === 0 ? `No results for “${text}”.` : `${count}${page.nextCursor ? ' or more' : ''} result${count === 1 ? '' : 's'} for “${text}”.`
  } catch (e) {
    searchError.value = e
    announcement.value = ''
  } finally {
    searching.value = false
  }
}

async function importResult(result: RepositorySearchResult) {
  importing.value = result.id
  delete importErrors.value[result.id]
  announcement.value = `Importing “${result.title}”…`
  try {
    const asset = await importFromRepository(props.projectId, result.id)
    added.value[result.id] = asset.filename
    announcement.value = `“${result.title}” was added to this project as ${asset.filename}.`
    emit('imported', asset)
    // The Import button that had the focus is gone; continue from the line that replaced it.
    await nextTick()
    document.getElementById(`added-${result.id}`)?.focus()
  } catch (e) {
    importErrors.value[result.id] = e
    announcement.value = ''
  } finally {
    importing.value = null
  }
}

/** What stands in place of the Import button. */
function state(result: RepositorySearchResult): 'added' | 'here' | 'blocked' | 'importable' {
  if (added.value[result.id]) return 'added'
  if (result.blockedCode === 'ALREADY_IMPORTED') return 'here'
  return result.blocked ? 'blocked' : 'importable'
}
</script>

<template>
  <form class="search-bar" role="search" @submit.prevent="search()">
    <select v-if="kinds.length > 1" v-model="kind" aria-label="Kind of asset" data-testid="repository-kind">
      <option v-for="k in kinds" :key="k.name" :value="k.name">{{ k.label }}</option>
    </select>
    <input
      ref="input"
      v-model="query"
      type="search"
      maxlength="200"
      placeholder="Title or creator"
      aria-label="Search the UNICHE Repository by title or creator"
      data-testid="repository-query"
    />
    <button type="submit" class="primary" :disabled="searching || !query.trim()" data-testid="repository-search">
      {{ searching ? 'Searching…' : 'Search' }}
    </button>
  </form>

  <p class="visually-hidden" aria-live="polite" data-testid="repository-status">{{ announcement }}</p>

  <ErrorNotice v-if="searchError" :error="searchError" @retry="search()" />

  <p v-if="results === null && !searching" class="hint">
    Search by title or creator. Imported items are copied into this project with their source and rights information.
  </p>
  <p v-else-if="results === null" class="loading">Searching…</p>
  <p v-else-if="results.length === 0" class="empty" data-testid="repository-empty">
    No {{ kindLabel }} found for “{{ searched }}”. The Repository matches words of the title or the creator's name; try
    a shorter or different term.
  </p>
  <template v-else>
    <p class="hint result-count">
      {{ results.length }}{{ nextCursor ? '+' : '' }} result{{ results.length === 1 ? '' : 's' }} for “{{ searched }}”
    </p>
    <ul class="results" data-testid="repository-results" :aria-busy="searching">
      <li
        v-for="result in results"
        :key="result.id"
        class="result"
        :class="{ unavailable: state(result) === 'blocked' }"
        :data-state="state(result)"
        data-testid="repository-result"
      >
        <AuthedImage v-if="result.hasPreview" :path="repositoryPreviewPath(projectId, result.id)" alt="" class="result-thumb" />
        <span v-else class="image-missing result-thumb">No preview</span>
        <div class="result-text">
          <h3 :id="`result-${result.id}`" class="result-title" :title="result.title">{{ result.title }}</h3>
          <p v-if="result.creators" class="result-line">{{ result.creators }}</p>
          <p v-else class="result-line hint">Creator not recorded</p>
          <p class="result-line hint">
            <span>{{ sourceLabel(result.source) }}</span>
            <span aria-hidden="true"> · </span>
            <a v-if="webLink(result.license)" :href="webLink(result.license)!" target="_blank" rel="noopener">{{ labelOf(LICENSES, result.license) }}</a>
            <span v-else-if="result.license">{{ labelOf(LICENSES, result.license) }}</span>
            <span v-else>License not stated</span>
          </p>
          <p v-if="state(result) === 'added'" :id="`added-${result.id}`" class="result-status ok" tabindex="-1" data-testid="repository-added">
            <span aria-hidden="true">✓ </span>Added to this project as {{ added[result.id] }}
          </p>
          <p v-else-if="state(result) === 'here'" class="result-status ok" data-testid="repository-here">
            <span aria-hidden="true">✓ </span>Already in this project
          </p>
          <p v-else-if="state(result) === 'blocked'" class="result-status" data-testid="repository-blocked">
            Cannot be imported: {{ result.blocked }}
          </p>
          <ErrorNotice v-if="importErrors[result.id]" :error="importErrors[result.id]" @retry="importResult(result)" />
        </div>
        <button
          v-if="state(result) === 'importable'"
          type="button"
          class="result-action"
          :disabled="importing !== null"
          :aria-describedby="`result-${result.id}`"
          data-testid="repository-import"
          @click="importResult(result)"
        >
          {{ importing === result.id ? 'Importing…' : 'Import' }}
        </button>
      </li>
    </ul>
    <button v-if="nextCursor" type="button" :disabled="searching" @click="search(true)">
      {{ searching ? 'Loading…' : 'Show more results' }}
    </button>
  </template>
</template>
