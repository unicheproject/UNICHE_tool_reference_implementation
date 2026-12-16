<script setup lang="ts">
// The audience-facing app. Anyone can open it; it shows what authors published and nothing else.
import { RouterLink, RouterView } from 'vue-router'
</script>

<template>
  <header class="app-header">
    <RouterLink to="/" class="brand">UNICHE tool — experience</RouterLink>
  </header>
  <main>
    <RouterView :key="$route.fullPath" />
  </main>
</template>
