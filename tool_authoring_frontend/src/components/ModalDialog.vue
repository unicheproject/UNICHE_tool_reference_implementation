<script setup lang="ts">
// The frame of every popup: a native <dialog>, opened as a modal when the component appears.
//
// The browser does the hard parts of a modal for us: it keeps the focus inside, makes the rest of
// the page inert, and closes on Escape. The parent shows the popup with v-if and removes it when
// it gets `close`.
import { onMounted, ref } from 'vue'

defineProps<{
  title: string
  /** For popups with two columns (asset on the left, details on the right). */
  wide?: boolean
}>()
const emit = defineEmits<{ close: [] }>()

const dialog = ref<HTMLDialogElement | null>(null)
onMounted(() => dialog.value?.showModal())
</script>

<template>
  <!-- `cancel` is the Escape key. It is turned into `close` so that the parent stays in charge. -->
  <dialog ref="dialog" class="modal" :class="{ wide }" data-testid="modal" @cancel.prevent="emit('close')">
    <header class="modal-head">
      <h2>{{ title }}</h2>
      <button type="button" class="icon-button" aria-label="Close" data-testid="modal-close" @click="emit('close')">
        <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M6 6l12 12M18 6L6 18" /></svg>
      </button>
    </header>
    <div class="modal-body">
      <slot />
    </div>
    <footer v-if="$slots.footer" class="modal-foot">
      <slot name="footer" />
    </footer>
  </dialog>
</template>
