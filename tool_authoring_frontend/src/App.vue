<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { apiBaseUrl, me, ping, type Me, type Ping } from './api'
import { idp, login, logout, profile } from './auth'

const props = defineProps<{ authenticated: boolean; silentCheckFailed: boolean }>()

const origin = window.location.origin
const user = profile()

const pingResult = ref<Ping | null>(null)
const pingError = ref<string | null>(null)
const meResult = ref<Me | null>(null)
const meError = ref<string | null>(null)
const loading = ref(false)

function message(e: unknown): string {
  // A CORS rejection reaches the page only as a generic network error; the reason is in the
  // browser console.
  return e instanceof Error ? e.message : String(e)
}

async function callBackend() {
  loading.value = true
  pingError.value = null
  meError.value = null
  try {
    pingResult.value = await ping()
  } catch (e) {
    pingResult.value = null
    pingError.value = message(e)
  }
  if (props.authenticated) {
    try {
      meResult.value = await me()
    } catch (e) {
      meResult.value = null
      meError.value = message(e)
    }
  }
  loading.value = false
}

onMounted(callBackend)
</script>

<template>
  <main>
    <h1>UNICHE tool — authoring</h1>
    <p class="tagline">Reference authoring frontend (tool_authoring_frontend)</p>

    <dl>
      <dt>This origin</dt>
      <dd><code>{{ origin }}</code></dd>
      <dt>Backend API</dt>
      <dd><code>{{ apiBaseUrl }}</code></dd>
      <dt>Identity provider</dt>
      <dd>
        <code>{{ idp.url }}/realms/{{ idp.realm }}</code>, client <code>{{ idp.clientId }}</code>
      </dd>
    </dl>

    <section v-if="authenticated && user" class="ok" data-testid="signed-in">
      <h2>Signed in</h2>
      <dl>
        <dt>Name</dt>
        <dd>{{ user.name ?? '—' }}</dd>
        <dt>Username</dt>
        <dd>{{ user.username ?? '—' }}</dd>
        <dt>Email</dt>
        <dd>{{ user.email ?? '—' }}</dd>
        <dt>Subject</dt>
        <dd><code>{{ user.subject }}</code></dd>
      </dl>
      <button type="button" @click="logout()">Sign out</button>
    </section>

    <section v-else class="neutral" data-testid="signed-out">
      <h2>Sign in required</h2>
      <p>Authors sign in with their UNICHE account.</p>
      <p v-if="silentCheckFailed" class="hint" data-testid="silent-check-failed">
        The silent sign-in check got no answer from the identity provider, so an existing session
        could not be detected. Signing in with the button still works. If this happens on every
        load, <code>{{ origin }}</code> is probably missing from the realm's
        <code>frame-ancestors</code> policy.
      </p>
      <button type="button" @click="login()">Sign in</button>
    </section>

    <h2 class="group">Backend</h2>
    <button type="button" :disabled="loading" @click="callBackend">
      {{ loading ? 'Calling…' : 'Call backend' }}
    </button>

    <section v-if="meResult" class="ok" data-testid="me-ok">
      <h2>Protected call accepted: <code>GET /me</code></h2>
      <p>The backend validated the token and read this identity from it.</p>
      <dl>
        <dt>Subject</dt>
        <dd><code>{{ meResult.subject }}</code></dd>
        <dt>Username</dt>
        <dd>{{ meResult.username ?? '—' }}</dd>
        <dt>Email</dt>
        <dd>{{ meResult.email ?? '—' }}</dd>
      </dl>
    </section>
    <section v-else-if="meError" class="failed" data-testid="me-failed">
      <h2>Protected call failed: <code>GET /me</code></h2>
      <p>{{ meError }}</p>
    </section>

    <section v-if="pingResult" class="ok" data-testid="ping-ok">
      <h2>Public call answered: <code>GET /public/ping</code></h2>
      <dl>
        <dt>Service</dt>
        <dd>{{ pingResult.service }}</dd>
        <dt>Server time</dt>
        <dd>{{ pingResult.time }}</dd>
        <dt>Database</dt>
        <dd>{{ pingResult.database }}</dd>
      </dl>
    </section>
    <section v-else-if="pingError" class="failed" data-testid="ping-failed">
      <h2>Public call failed: <code>GET /public/ping</code></h2>
      <p>{{ pingError }}</p>
      <p>
        Check that <code>{{ origin }}</code> is in the backend's <code>CORS_ALLOWED_ORIGINS</code> and that
        the backend is up.
      </p>
    </section>
  </main>
</template>
