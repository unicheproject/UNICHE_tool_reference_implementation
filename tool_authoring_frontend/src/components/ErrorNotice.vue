<script setup lang="ts">
// Shows a failed call, with the one next step that can help:
//   503, no connection           "Try again": the platform or the network may be back
//   REPOSITORY_AUTH_REJECTED     "Sign in again": the Repository refused the sign-in; retrying
//                                the same request would only be refused again
//   anything else (403, 409, …)  no button: repeating it changes nothing; the message says why
// A 503 is kept apart from the rest on purpose: "the platform is down" must never look like "you
// have nothing here".
import { computed } from 'vue'
import { login } from '../platform/auth'
import { ApiError } from '../platform/http'

const props = withDefaults(
  defineProps<{
    error: unknown
    /** False where the popup's own primary button already is the retry (no second, equal button). */
    offerRetry?: boolean
  }>(),
  { offerRetry: true },
)
defineEmits<{ retry: [] }>()

const status = computed(() => (props.error instanceof ApiError ? props.error.status : -1))
const code = computed(() => (props.error instanceof ApiError ? props.error.code : ''))
const message = computed(() => (props.error instanceof Error ? props.error.message : String(props.error)))
const signInAgain = computed(() => code.value === 'REPOSITORY_AUTH_REJECTED')
const retryable = computed(() => props.offerRetry && !signInAgain.value && (status.value === 503 || status.value === 0))
</script>

<template>
  <section class="failed" role="alert" data-testid="error">
    <p>{{ message }}</p>
    <button v-if="retryable" type="button" @click="$emit('retry')">Try again</button>
    <button v-if="signInAgain" type="button" data-testid="sign-in-again" @click="login()">Sign in again</button>
  </section>
</template>
