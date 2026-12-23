<script setup>
import { onMounted, ref } from 'vue';
import { X } from 'lucide-vue-next';
import { error, busy } from './api';
defineProps(['title']);
defineEmits(['close']);
const dialog = ref();
onMounted(() => {
  error.value = '';
  dialog.value.showModal();
});
</script>
<template>
  <dialog
    ref="dialog"
    aria-labelledby="heading"
    @close="
      error = '';
      $emit('close');
    "
    @cancel="busy && $event.preventDefault()"
  >
    <header>
      <h2 id="heading">{{ title }}</h2>
      <button aria-label="Закрыть" :disabled="busy" @click="dialog.close()"><X /></button>
    </header>
    <slot />
    <p class="bad" role="alert" v-if="error">{{ error }}</p>
  </dialog>
</template>
