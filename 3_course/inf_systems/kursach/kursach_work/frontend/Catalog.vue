<script setup>
import { ref, watch } from 'vue';
import { Check, ChevronRight } from 'lucide-vue-next';
import { actor, api, post, put, run, busy, date, period, money, error, label, notice } from './api';
import Silicon from './Silicon.vue';
import Panel from './Panel.vue';
import OfferForm from './OfferForm.vue';

const props = defineProps(['rows', 'offerId']);
const emit = defineEmits(['select', 'refresh']);
const compact = ref(false), editing = ref(false), machines = ref();
const selected = ref(), detail = ref(), booked = ref();
const range = ref(period()), quote = ref(), accepted = ref(false);
const days = ['', 'Пн', 'Вт', 'Ср', 'Чт', 'Пт', 'Сб', 'Вс'];

watch([machines, selected], ([list], _, cleanup) => {
  const row = list?.querySelector('[aria-pressed=true]');
  if (!row) return;
  const observer = new ResizeObserver(() => {
    list.style.setProperty('--top', row.offsetTop + 'px');
    list.style.setProperty('--height', row.offsetHeight + 'px');
  });
  observer.observe(list);
  observer.observe(row);
  cleanup(() => observer.disconnect());
}, { flush: 'post' });

function reset() {
  quote.value = null;
  accepted.value = false;
  error.value = '';
}
watch(range, reset, { deep: true });
async function choose(item, manual = false) {
  if (manual) {
    compact.value = matchMedia('(max-width: 900px)').matches;
    emit('select', item.id);
  }
  selected.value = item;
  editing.value = false;
  detail.value = booked.value = null;
  reset();
  if (!item) return;
  try {
    const data = await api('offers/' + item.id);
    if (selected.value === item) detail.value = data;
  } catch (e) {
    if (selected.value === item) error.value = e.message;
  }
}
watch(() => props.rows, rows => choose(rows.find(row => row.id === props.offerId) ?? rows[0]), { immediate: true });

function submit() {
  run(async () => {
    const offerId = selected.value.id;
    const { start, end } = range.value;
    if (start >= end) throw Error('Окончание должно быть позже начала.');
    if (!quote.value?.available) {
      quote.value = await api('offers/' + offerId + '/availability', { start: start + ':00Z', end: end + ':00Z' });
      return;
    }
    const { cost, deposit, equipmentIds } = quote.value;
    reset();
    booked.value = await post('rentals', { offerId, tenantId: actor.value, start, end, acceptedTerms: true,
      expectedCost: cost, expectedDeposit: deposit, equipmentIds });
  });
}
function withdraw() {
  if (!window.confirm('Снять публикацию? Действующие договоры сохранятся.')) return;
  run(async () => {
    await put('offers/' + selected.value.id + '/withdrawal');
    notice.value = 'Предложение снято с публикации';
    emit('refresh');
  });
}
</script>
<template>
  <div v-if="selected" class="browser">
    <section ref="machines" class="machines" aria-label="Предложения">
      <div class="columns">
        <span>Конфигурация</span><span>Видеопамять</span><span>ОЗУ</span><span>Цена за час</span><span />
      </div>
      <button v-for="r in rows" :key="r.id" class="machine" :aria-pressed="selected.id === r.id"
        :disabled="busy" @click="choose(r, true)">
        <span><strong>{{ r.gpu || r.cpu || 'Кластер №' + r.clusterId }}</strong>
          <small>{{ r.gpu ? r.cpu : r.softwareEnvironment || 'Несколько узлов' }}</small></span>
        <span>{{ r.videoMemoryGb ? r.videoMemoryGb + ' ГБ' : '—' }}</span>
        <span>{{ r.ramGb ? r.ramGb + ' ГБ' : '—' }}</span>
        <span>{{ r.price ? 'от ' + money(r.price) : '—' }}</span>
        <Check v-if="r.id === selected.id" aria-hidden="true" />
        <ChevronRight :class="{ alternate: r.id === selected.id }" aria-hidden="true" />
      </button>
    </section>
    <component
      :is="compact ? Panel : 'section'"
      class="booking"
      :title="compact ? 'Предложение №' + selected.id : null"
      @close="compact = false"
    >
      <div class="device">
        <Silicon :kind="selected.gpu ? 'gpu' : selected.cpu ? 'cpu' : 'cluster'" />
        <small v-if="!compact">Предложение №{{ selected.id }}</small>
        <h2 :key="selected.id">{{ selected.gpu || selected.cpu || 'Кластер №' + selected.clusterId }}</h2>
        <p v-if="selected.gpu">{{ selected.cpu }}</p>
      </div>
      <dl v-if="selected.cpu">
        <div v-if="selected.videoMemoryGb"><dt>Видеопамять</dt><dd>{{ selected.videoMemoryGb }} ГБ</dd></div>
        <div><dt>ОЗУ</dt><dd>{{ selected.ramGb }} ГБ</dd></div>
        <div><dt>Диск</dt><dd>{{ selected.storageGb }} ГБ</dd></div>
      </dl>
      <p class="software" v-if="selected.softwareEnvironment">{{ selected.softwareEnvironment }}</p>
      <template v-if="detail">
        <small>Провайдер №{{ detail.providerId }}</small>
        <details :key="selected.id">
          <summary>Тарифы и расписание</summary>
          <p v-for="node in detail.nodes" :key="node.id">
            Узел №{{ node.id }} · {{ node.gpu || node.cpu }} · {{ node.ramGb }} ГБ ОЗУ
          </p>
          <p v-for="a in detail.availability" :key="a.start">{{ date(a.start) }} – {{ date(a.end) }} UTC</p>
          <small>{{ detail.offer.timezone }}</small>
          <div class="line" v-for="t in detail.tariffs" :key="t.dayOfWeek + t.timeFrom">
            {{ days[t.dayOfWeek] }} {{ t.timeFrom.slice(0, 5) }} – {{ t.timeTo.slice(0, 5) }}
            <b>{{ money(t.pricePerHour) }}/ч</b>
          </div>
        </details>
        <OfferForm v-if="editing" :detail="detail" @cancel="editing = false" @saved="emit('refresh')" />
        <div v-else-if="actor === detail.providerId" class="actions">
          <button @click="editing = true">Изменить</button>
          <button class="danger" :disabled="busy" @click="withdraw">Снять с публикации</button>
        </div>
        <div v-else-if="booked" role="status">
          Аренда №{{ booked.id }} · {{ label(booked.status) }} · {{ money(booked.cost) }}
          <p><a :href="'#rentals/' + booked.id">Мои аренды</a></p>
          <button @click="booked = null">Другой период</button>
        </div>
        <form v-else @submit.prevent="submit">
          <div class="line"><h3>Период аренды</h3><small>UTC</small></div>
          <fieldset :disabled="busy">
            <label>С<input type="datetime-local" name="start" required v-model="range.start" /></label>
            <label>До<input type="datetime-local" name="end" :min="range.start" required v-model="range.end" /></label>
          </fieldset>
          <p role="status" v-if="quote">{{ quote.available
            ? 'Аренда ' + money(quote.cost) + ' · Ваш залог ' + money(quote.deposit) : quote.reason }}</p>
          <label v-if="quote?.available" class="check">
            <input type="checkbox" required v-model="accepted" />Принимаю тариф и условия аренды с резервированием залога
          </label>
          <button class="primary" :disabled="busy">{{ busy ? 'Подождите…' : quote?.available ? 'Забронировать' : 'Проверить доступность' }}</button>
        </form>
      </template>
      <p v-else-if="!error">Загружаем предложение…</p>
      <p class="bad" role="alert" v-if="error">{{ error }}</p>
    </component>
  </div>
</template>
