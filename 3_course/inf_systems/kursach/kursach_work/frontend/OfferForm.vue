<script setup>
import { ref } from 'vue';
import { busy, notice, post, put, run, period, input } from './api';
import Period from './Period.vue';

const props = defineProps(['equipmentId', 'detail']);
const emit = defineEmits(['saved', 'cancel']);
const old = props.detail?.offer;
const node = old?.equipmentId ?? props.equipmentId;
const cluster = ref(old?.clusterId);
const window = props.detail?.availability.find(p => Date.parse(p.end) > Date.now());
const range = ref(window ? { start: input(window.start), end: input(window.end) } : period());
const rates = new Set(props.detail?.tariffs.map(t => t.pricePerHour));
const price = ref(rates.size === 1 ? [...rates][0] : null);

function save() {
  run(async () => {
    const body = {
      equipmentId: node, clusterId: cluster.value, availability: [range.value],
      tariffs: Array.from({ length: 7 }, (_, i) => ({
        dayOfWeek: i + 1, timeFrom: '00:00', timeTo: '24:00', pricePerHour: price.value,
      })),
    };
    const result = await (old ? put('offers/' + old.id, body) : post('offers', body));
    notice.value = 'Предложение №' + result.offer.id + ' опубликовано';
    emit('saved', result.offer.id);
  });
}
</script>

<template>
  <form @submit.prevent="save">
    <strong v-if="node">Узел №{{ node }}</strong>
    <label v-else>Кластер №<input required type="number" min="1" :readonly="!!old" v-model="cluster" /></label>
    <p v-if="old">Новая публикация заменит прежнее расписание и тарифы. Оформленные договоры сохранятся.</p>
    <Period :value="range" />
    <label>Единая ставка, ₽/ч<input required type="number" min=".01" step=".01" v-model="price" /></label>
    <button class="primary" :disabled="busy">{{ old ? 'Заменить публикацию' : 'Опубликовать' }}</button>
    <button v-if="old" type="button" :disabled="busy" @click="emit('cancel')">Отмена</button>
  </form>
</template>
