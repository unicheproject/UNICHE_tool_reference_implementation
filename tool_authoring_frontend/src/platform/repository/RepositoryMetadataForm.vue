<script setup lang="ts">
// The form for a Repository asset's metadata: every field the Repository accepts, in its four
// groups (identity, place, time, rights). Used by the export popup; the edit popup will reuse it
// once editing is offered.
//
// Only a title is required. Rows left empty are simply not sent (see metadata.ts).
//
// What a curator decides on every time (title, creators, rights) is shown; the rest of what the
// Repository accepts is folded away under "More details", so that the form stays proportionate to
// a quick export and complete for a careful one.
import { useId } from 'vue'
import RepeatList from './RepeatList.vue'
import type { MetadataDraft } from './metadata'
import { LANGUAGES, LICENSES, PLACE_ROLES } from './options'

// The draft is edited in place; the parent made it for this form and reads it on submit.
defineProps<{
  draft: MetadataDraft
  typeLabel: string
  /** Shown under the title fields, which are then marked invalid. */
  titleError?: string | null
}>()

const titleErrorId = useId()
</script>

<template>
  <fieldset>
    <legend>Identity</legend>
    <p class="hint">Type: {{ typeLabel }}</p>

    <span class="field-label">Title <small>(required; one per language)</small></span>
    <RepeatList :items="draft.titles" :make="() => ({ lang: 'en', value: '' })" add-label="Add title in another language" :min="1">
      <template #default="{ item, index }">
        <select v-model="item.lang" aria-label="Language of the title">
          <option v-for="language in LANGUAGES" :key="language.value" :value="language.value">{{ language.label }}</option>
        </select>
        <input
          v-model="item.value"
          type="text"
          maxlength="500"
          aria-label="Title"
          :autofocus="index === 0"
          :aria-invalid="titleError ? 'true' : undefined"
          :aria-describedby="titleError ? titleErrorId : undefined"
          :data-testid="index === 0 ? 'export-title' : undefined"
        />
      </template>
    </RepeatList>
    <p v-if="titleError" :id="titleErrorId" class="field-error" data-testid="export-title-error">{{ titleError }}</p>

    <span class="field-label">Creators <small>(who made the object; leave empty if unknown)</small></span>
    <RepeatList :items="draft.creators" :make="() => ({ name: '', role: '', uri: '' })" add-label="Add creator">
      <template #default="{ item }">
        <input v-model="item.name" type="text" placeholder="Name" aria-label="Creator name" />
        <input v-model="item.role" type="text" placeholder="Role, e.g. photographer" aria-label="Creator role" />
        <input v-model="item.uri" type="url" placeholder="Link (URI)" aria-label="Creator link" />
      </template>
    </RepeatList>
  </fieldset>

  <fieldset>
    <legend>Rights</legend>
    <label>
      License
      <select v-model="draft.license" data-testid="export-license">
        <option value="">Not stated</option>
        <option v-for="license in LICENSES" :key="license.value" :value="license.value">{{ license.label }}</option>
      </select>
    </label>
    <label>
      Copyright statement <small>(free text, as the rights holder wrote it)</small>
      <textarea v-model="draft.copyrightStatement" rows="2"></textarea>
    </label>
  </fieldset>

  <details class="more-fields">
  <summary>More details <small>(optional: description, subjects, keywords, place, time)</small></summary>
  <fieldset>
    <legend>Description and subjects</legend>
    <span class="field-label">Description</span>
    <RepeatList :items="draft.descriptions" :make="() => ({ lang: 'en', value: '' })" add-label="Add description">
      <template #default="{ item }">
        <select v-model="item.lang" aria-label="Language of the description">
          <option v-for="language in LANGUAGES" :key="language.value" :value="language.value">{{ language.label }}</option>
        </select>
        <textarea v-model="item.value" rows="3" aria-label="Description"></textarea>
      </template>
    </RepeatList>

    <span class="field-label">Subjects <small>(Getty AAT terms)</small></span>
    <RepeatList :items="draft.subjects" :make="() => ({ label: '', uri: '' })" add-label="Add subject">
      <template #default="{ item }">
        <input v-model="item.label" type="text" placeholder="Term" aria-label="Subject term" />
        <input v-model="item.uri" type="url" placeholder="Link (URI)" aria-label="Subject link" />
      </template>
    </RepeatList>

    <label>
      Keywords <small>(free tags, separated by commas)</small>
      <input v-model="draft.keywords" type="text" data-testid="export-keywords" />
    </label>
  </fieldset>

  <fieldset>
    <legend>Place</legend>
    <RepeatList
      :items="draft.places"
      :make="() => ({ role: 'currentLocation', name: '', uri: '', lat: '', lon: '' })"
      add-label="Add place"
    >
      <template #default="{ item }">
        <select v-model="item.role" aria-label="Role of the place">
          <option v-for="role in PLACE_ROLES" :key="role.value" :value="role.value">{{ role.label }}</option>
        </select>
        <input v-model="item.name" type="text" placeholder="Name" aria-label="Place name" />
        <input v-model="item.uri" type="url" placeholder="Link (URI), e.g. Wikidata" aria-label="Place link" />
        <input v-model="item.lat" type="number" step="any" min="-90" max="90" placeholder="Latitude" aria-label="Latitude" />
        <input v-model="item.lon" type="number" step="any" min="-180" max="180" placeholder="Longitude" aria-label="Longitude" />
      </template>
    </RepeatList>
  </fieldset>

  <fieldset>
    <legend>Time</legend>
    <span class="field-label">Dates</span>
    <RepeatList :items="draft.dates" :make="() => ({ raw: '', from: '', to: '' })" add-label="Add date">
      <template #default="{ item }">
        <input v-model="item.raw" type="text" placeholder="Date, e.g. 8th century AD" aria-label="Date" />
        <input v-model="item.from" type="text" placeholder="From, e.g. 0700" aria-label="Start of the range" />
        <input v-model="item.to" type="text" placeholder="To, e.g. 0799" aria-label="End of the range" />
      </template>
    </RepeatList>
    <span class="field-label">Periods</span>
    <RepeatList :items="draft.periods" :make="() => ({ label: '', uri: '' })" add-label="Add period">
      <template #default="{ item }">
        <input v-model="item.label" type="text" placeholder="Period" aria-label="Period" />
        <input v-model="item.uri" type="url" placeholder="Link (URI)" aria-label="Period link" />
      </template>
    </RepeatList>
  </fieldset>

  </details>
</template>
