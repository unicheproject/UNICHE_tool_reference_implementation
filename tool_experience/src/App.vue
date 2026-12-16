<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { apiBaseUrl, ping, type Ping } from './api'

const origin = window.location.origin
const result = ref<Ping | null>(null)
const error = ref<string | null>(null)
const loading = ref(false)

async function callBackend() {
  loading.value = true
  error.value = null
  try {
    result.value = await ping()
  } catch (e) {
    result.value = null
    // A CORS rejection reaches the page only as a generic network error; the reason is in the
    // browser console.
    error.value = e instanceof Error ? e.message : String(e)
  } finally {
    loading.value = false
  }
}

onMounted(callBackend)
</script>

<template>
  <main>
    <h1>UNICHE tool — experience</h1>
    <p class="tagline">Reference experience frontend (tool_experience)</p>

    <dl>
      <dt>This origin</dt>
      <dd><code>{{ origin }}</code></dd>
      <dt>Backend API</dt>
      <dd><code>{{ apiBaseUrl }}/public</code></dd>
      <dt>Sign-in</dt>
      <dd>none: this app is anonymous</dd>
    </dl>

    <button type="button" :disabled="loading" @click="callBackend">
      {{ loading ? 'Calling…' : 'Call backend' }}
    </button>

    <section v-if="result" class="ok" data-testid="ping-ok">
      <h2>Backend answered</h2>
      <dl>
        <dt>Service</dt>
        <dd>{{ result.service }}</dd>
        <dt>Server time</dt>
        <dd>{{ result.time }}</dd>
        <dt>Database</dt>
        <dd>{{ result.database }}</dd>
      </dl>
    </section>

    <section v-else-if="error" class="failed" data-testid="ping-failed">
      <h2>Call failed</h2>
      <p>{{ error }}</p>
      <p>
        Check that <code>{{ origin }}</code> is in the backend's <code>CORS_ALLOWED_ORIGINS</code> and that
        the backend is up.
      </p>
    </section>
  </main>
</template>
