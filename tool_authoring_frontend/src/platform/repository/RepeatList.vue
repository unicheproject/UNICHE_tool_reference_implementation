<script setup lang="ts" generic="T">
// A list of rows the user can add to and remove from: titles, creators, places, dates. The row's
// inputs come from the parent through the default slot; this component only owns the list.
//
// It changes the array it was given in place. The array belongs to a draft object that the
// parent created for exactly this purpose.
defineProps<{
  items: T[]
  /** A new, empty row. */
  make: () => T
  /** Text of the add button, e.g. "Add creator". */
  addLabel: string
  /** Rows that cannot be removed (a title must stay). */
  min?: number
}>()
</script>

<template>
  <div class="repeat">
    <div v-for="(item, index) in items" :key="index" class="repeat-row">
      <div class="repeat-fields"><slot :item="item" :index="index" /></div>
      <button
        v-if="items.length > (min ?? 0)"
        type="button"
        class="icon-button"
        aria-label="Remove"
        @click="items.splice(index, 1)"
      >
        <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M6 6l12 12M18 6L6 18" /></svg>
      </button>
    </div>
    <button type="button" class="link-button" @click="items.push(make())">+ {{ addLabel }}</button>
  </div>
</template>
