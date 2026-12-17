<script setup lang="ts">
// The frame of every popup: a native <dialog>, opened as a modal when the component appears.
//
// The browser does the hard parts of a modal for us: it keeps the focus inside, makes the rest of
// the page inert, and closes on Escape. The parent shows the popup with v-if and removes it when
// it gets `close`.
//
// Two things the browser does not do here, because the popup is removed rather than closed:
//   focus   it goes back to the control that opened the popup, so a keyboard user carries on
//           where they were. Put `autofocus` on the field a popup should start in; without one
//           the browser starts at the first control (the close button).
//   Escape  also works when the focused element was removed from inside the popup (a list that
//           re-rendered), where the browser would no longer send `cancel`.
import { onBeforeUnmount, onMounted, ref, useId } from 'vue'

const props = withDefaults(
  defineProps<{
    title: string
    /** For popups with two columns (asset on the left, details on the right). */
    wide?: boolean
    /** False while something must not be interrupted (an export in flight): no close, no Escape. */
    closable?: boolean
  }>(),
  { wide: false, closable: true },
)
const emit = defineEmits<{ close: [] }>()

const dialog = ref<HTMLDialogElement | null>(null)
const titleId = useId()
let opener: HTMLElement | null = null

function requestClose() {
  if (props.closable) emit('close')
}

function onKeydown(event: KeyboardEvent) {
  // Only when focus fell out of the dialog; inside it, the dialog's own `cancel` handles Escape.
  if (event.key === 'Escape' && !dialog.value?.contains(document.activeElement)) {
    event.preventDefault()
    requestClose()
  }
}

onMounted(() => {
  opener = document.activeElement instanceof HTMLElement ? document.activeElement : null
  dialog.value?.showModal()
  document.addEventListener('keydown', onKeydown)
})

onBeforeUnmount(() => {
  document.removeEventListener('keydown', onKeydown)
  const target = opener
  // After the dialog is gone; the opener may itself have been replaced meanwhile.
  queueMicrotask(() => {
    if (target?.isConnected) target.focus()
  })
})
</script>

<template>
  <!-- `cancel` is the Escape key. It is turned into `close` so that the parent stays in charge. -->
  <dialog
    ref="dialog"
    class="modal"
    :class="{ wide }"
    :aria-labelledby="titleId"
    data-testid="modal"
    @cancel.prevent="requestClose"
  >
    <header class="modal-head">
      <h2 :id="titleId">{{ title }}</h2>
      <button type="button" class="icon-button" aria-label="Close" data-testid="modal-close" :disabled="!closable" @click="requestClose">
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
