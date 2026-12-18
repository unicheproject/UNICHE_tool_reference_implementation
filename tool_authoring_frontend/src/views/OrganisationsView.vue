<script setup lang="ts">
// First page: choose the organisation to work in. The list is exactly what the Catalogue lets this
// user reach, so every entry is eligible and there is nothing to filter here.
import { onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'
import AuthedImage from '../components/AuthedImage.vue'
import ErrorNotice from '../components/ErrorNotice.vue'
import { listOrganisations, organisationImagePath, type Organisation } from '../api/organisations'

const organisations = ref<Organisation[] | null>(null)
const error = ref<unknown>(null)

async function load() {
  error.value = null
  try {
    organisations.value = await listOrganisations()
  } catch (e) {
    error.value = e
  }
}

onMounted(load)
</script>

<template>
  <h1>Organisations</h1>
  <ErrorNotice v-if="error" :error="error" @retry="load" />
  <p v-else-if="organisations === null" class="loading">Loading…</p>
  <p v-else-if="organisations.length === 0" class="empty" data-testid="no-organisations">
    No organisation found. You are not a manager of an organisation and no project has been shared
    with you yet.
  </p>
  <ul v-else class="cards" data-testid="organisations">
    <li v-for="organisation in organisations" :key="organisation.id">
      <RouterLink :to="{ name: 'organisation', params: { orgId: organisation.id } }" class="card">
        <AuthedImage
          v-if="organisation.hasImage"
          :path="organisationImagePath(organisation.id)"
          :alt="`Image of ${organisation.name}`"
          class="thumb"
        />
        <span v-else class="thumb placeholder" aria-hidden="true">{{ organisation.name.charAt(0) }}</span>
        <span class="card-title">{{ organisation.name }}</span>
        <span v-if="organisation.canManage" class="badge">Manager</span>
        <span v-else-if="organisation.canCreateProject" class="badge">Member</span>
      </RouterLink>
    </li>
  </ul>
</template>
