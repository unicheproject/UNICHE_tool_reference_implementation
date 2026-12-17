<script setup lang="ts">
// A Repository asset's metadata, read-only: every field that has a value, nothing for those that
// have none. Text is rendered as text; a link becomes a link only when it is an http(s) address.
// Order: what identifies and attributes the asset first (title, creators, rights), then the rest.
import { webLink, type AssetMetadata } from './api'
import { LANGUAGES, LICENSES, PLACE_ROLES, labelOf } from './options'

defineProps<{ metadata: AssetMetadata }>()
</script>

<template>
  <dl class="metadata" data-testid="repository-metadata">
    <template v-for="title in metadata.identity.title" :key="`t-${title.lang}`">
      <dt>Title <small>{{ labelOf(LANGUAGES, title.lang) }}</small></dt>
      <dd>{{ title.value }}</dd>
    </template>
    <template v-if="metadata.identity.creators?.length">
      <dt>Creators</dt>
      <dd>
        <div v-for="(creator, index) in metadata.identity.creators" :key="index">
          <a v-if="webLink(creator.uri)" :href="webLink(creator.uri)!" target="_blank" rel="noopener">{{ creator.name }}</a>
          <template v-else>{{ creator.name }}</template>
          <template v-if="creator.role"> ({{ creator.role }})</template>
        </div>
      </dd>
    </template>
    <template v-if="metadata.rights?.license">
      <dt>License</dt>
      <dd>
        <a v-if="webLink(metadata.rights.license)" :href="webLink(metadata.rights.license)!" target="_blank" rel="noopener">
          {{ labelOf(LICENSES, metadata.rights.license) }}
        </a>
        <template v-else>{{ metadata.rights.license }}</template>
      </dd>
    </template>
    <template v-if="metadata.rights?.copyrightStatement">
      <dt>Copyright</dt>
      <dd class="prose">{{ metadata.rights.copyrightStatement }}</dd>
    </template>
    <template v-for="description in metadata.identity.description ?? []" :key="`d-${description.lang}`">
      <dt>Description <small>{{ labelOf(LANGUAGES, description.lang) }}</small></dt>
      <dd class="prose">{{ description.value }}</dd>
    </template>
    <template v-if="metadata.identity.subjects?.length">
      <dt>Subjects</dt>
      <dd>
        <div v-for="(subject, index) in metadata.identity.subjects" :key="index">
          <a v-if="webLink(subject.uri)" :href="webLink(subject.uri)!" target="_blank" rel="noopener">{{ subject.label }}</a>
          <template v-else>{{ subject.label }}</template>
        </div>
      </dd>
    </template>
    <template v-if="metadata.identity.keywords?.length">
      <dt>Keywords</dt>
      <dd>{{ metadata.identity.keywords.join(', ') }}</dd>
    </template>
    <template v-if="metadata.place?.places?.length">
      <dt>Places</dt>
      <dd>
        <div v-for="(place, index) in metadata.place.places" :key="index">
          {{ labelOf(PLACE_ROLES, place.role) }}:
          <a v-if="webLink(place.uri)" :href="webLink(place.uri)!" target="_blank" rel="noopener">{{ place.name }}</a>
          <template v-else>{{ place.name }}</template>
          <template v-if="place.lat != null && place.lon != null"> ({{ place.lat }}, {{ place.lon }})</template>
        </div>
      </dd>
    </template>
    <template v-if="metadata.time?.dates?.length">
      <dt>Dates</dt>
      <dd>
        <div v-for="(date, index) in metadata.time.dates" :key="index">
          {{ date.raw }}
          <template v-if="date.from || date.to"> ({{ date.from ?? '?' }} to {{ date.to ?? '?' }})</template>
        </div>
      </dd>
    </template>
    <template v-if="metadata.time?.periods?.length">
      <dt>Periods</dt>
      <dd>
        <div v-for="(period, index) in metadata.time.periods" :key="index">
          <a v-if="webLink(period.uri)" :href="webLink(period.uri)!" target="_blank" rel="noopener">{{ period.label }}</a>
          <template v-else>{{ period.label }}</template>
        </div>
      </dd>
    </template>
  </dl>
</template>
