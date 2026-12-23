<script setup>
defineProps(['value']);
</script>
<template>
  <div class="pair">
    <label>Начало, UTC<input required type="datetime-local" v-model="value.start" /></label
    ><label
      >Окончание, UTC<input required type="datetime-local" :min="value.start" v-model="value.end"
    /></label>
  </div>
</template>
