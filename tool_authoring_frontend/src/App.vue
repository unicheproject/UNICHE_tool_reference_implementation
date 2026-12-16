<script setup lang="ts">
// The frame around every page: who is signed in, and the sign-in gate when nobody is.
// Nothing below the gate renders signed out, so the views can assume a user.
import { RouterLink, RouterView } from 'vue-router'
import Diagnostics from './components/Diagnostics.vue'
import { login, logout, profile } from './platform/auth'

defineProps<{ authenticated: boolean; silentCheckFailed: boolean }>()

const origin = window.location.origin
const user = profile()
</script>

<template>
  <header class="app-header">
    <RouterLink to="/" class="brand">UNICHE tool — authoring</RouterLink>
    <div v-if="authenticated && user" class="user" data-testid="signed-in">
      <span>{{ user.name ?? user.username }}</span>
      <button type="button" @click="logout()">Sign out</button>
    </div>
  </header>

  <main>
    <template v-if="authenticated">
      <RouterView :key="$route.fullPath" />
      <Diagnostics />
    </template>

    <section v-else class="neutral" data-testid="signed-out">
      <h1>Sign in required</h1>
      <p>Authors sign in with their UNICHE account.</p>
      <p v-if="silentCheckFailed" class="hint" data-testid="silent-check-failed">
        The silent sign-in check got no answer from the identity provider, so an existing session
        could not be detected. Signing in with the button still works. If this happens on every
        load, <code>{{ origin }}</code> is probably missing from the realm's
        <code>frame-ancestors</code> policy.
      </p>
      <button type="button" class="primary" @click="login()">Sign in</button>
    </section>
  </main>
</template>
