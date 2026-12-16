<script setup lang="ts">
// Folded-away panel that proves the plumbing: the anonymous ping (backend and database reachable,
// CORS in order) and GET /me (the backend accepted the token and read the identity from it).
import { ref } from 'vue'
import { me, ping, type Me, type Ping } from '../api/system'
import { apiBaseUrl } from '../platform/http'
import { idp } from '../platform/auth'

const pingResult = ref<Ping | null>(null)
const meResult = ref<Me | null>(null)
const error = ref<string | null>(null)

async function run() {
  error.value = null
  try {
    pingResult.value = await ping()
    meResult.value = await me()
  } catch (e) {
    error.value = e instanceof Error ? e.message : String(e)
  }
}
</script>

<template>
  <details class="diagnostics" @toggle="($event.target as HTMLDetailsElement).open && run()">
    <summary>Diagnostics</summary>
    <dl>
      <dt>Backend API</dt>
      <dd><code>{{ apiBaseUrl }}</code></dd>
      <dt>Identity provider</dt>
      <dd>
        <code>{{ idp.url }}/realms/{{ idp.realm }}</code>, client <code>{{ idp.clientId }}</code>
      </dd>
      <template v-if="pingResult">
        <dt>Public ping</dt>
        <dd data-testid="ping-ok">{{ pingResult.service }}, {{ pingResult.database }}</dd>
      </template>
      <template v-if="meResult">
        <dt>Token accepted as</dt>
        <dd data-testid="me-ok">
          {{ meResult.username }} (<code>{{ meResult.subject }}</code>)
        </dd>
      </template>
    </dl>
    <p v-if="error" class="error-text">{{ error }}</p>
  </details>
</template>
