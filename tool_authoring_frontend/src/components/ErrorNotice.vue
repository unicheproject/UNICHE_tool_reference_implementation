<script setup lang="ts">
// Shows a failed call. A 503 is kept apart from the rest on purpose: "the platform is down" must
// never look like "you have nothing here".
import { computed } from 'vue'
import { ApiError } from '../platform/http'

const props = defineProps<{ error: unknown }>()
defineEmits<{ retry: [] }>()

const status = computed(() => (props.error instanceof ApiError ? props.error.status : -1))
const message = computed(() => (props.error instanceof Error ? props.error.message : String(props.error)))
const retryable = computed(() => status.value === 503 || status.value === 0)
</script>

<template>
  <section class="failed" role="alert" data-testid="error">
    <p>{{ message }}</p>
    <button v-if="retryable" type="button" @click="$emit('retry')">Try again</button>
  </section>
</template>
