<script setup lang="ts">
// Shows an image that lives behind a protected route.
//
// A plain <img src="…"> cannot send the bearer token, so the browser would get a 401. Instead the
// bytes are fetched with the token and handed to the <img> as an object URL, which is released
// again when the component goes away or shows something else.
import { onBeforeUnmount, ref, watch } from 'vue'
import { apiBlob } from '../platform/http'

const props = defineProps<{
  /** API path of the image, e.g. /projects/{id}/image. */
  path: string
  alt: string
  /** Change it to fetch again although the path is the same (the image behind it was replaced). */
  version?: number
}>()

const url = ref<string | null>(null)
const failed = ref(false)

function release() {
  if (url.value) {
    URL.revokeObjectURL(url.value)
    url.value = null
  }
}

async function load() {
  release()
  failed.value = false
  try {
    const blob = await apiBlob(props.path)
    url.value = URL.createObjectURL(blob)
  } catch {
    failed.value = true
  }
}

watch(() => [props.path, props.version], load, { immediate: true })
onBeforeUnmount(release)
</script>

<template>
  <img v-if="url" :src="url" :alt="alt" />
  <span v-else-if="failed" class="image-missing">Image unavailable</span>
  <span v-else class="image-loading" aria-hidden="true"></span>
</template>
