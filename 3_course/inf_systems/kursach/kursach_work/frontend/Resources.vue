<script setup>
import { ChevronRight } from 'lucide-vue-next';
import { ref, onMounted } from 'vue';
import { api, actor, busy, date, label, money, post, put, run, notice } from './api';
import Panel from './Panel.vue';
import OfferForm from './OfferForm.vue';

const props = defineProps(['tab', 'rows', 'openId']);
const emit = defineEmits(['refresh']);
const title = ref(''), item = ref({}), id = ref(), signed = ref(false);
const interval = new Intl.DateTimeFormat('ru-RU', { dateStyle: 'short', timeStyle: 'short', timeZone: 'UTC' });
const fields = { ramGb: 'Оперативная память, ГБ', storageGb: 'Диск, ГБ', networkMbps: 'Сеть, Мбит/с' };
onMounted(() => { if (props.openId && props.tab === 'rentals') show(props.openId); });

function show(number) {
  run(async () => {
    item.value = await api('rentals/' + number);
    signed.value = false;
    title.value = 'Аренда №' + number;
  });
}
function publish(number) {
  id.value = number;
  title.value = 'Публикация предложения';
}
function save() {
  run(async () => {
    if (props.tab === 'equipment') {
      const row = await post('equipment', item.value);
      notice.value = 'Узел №' + row.id + ' зарегистрирован';
    } else {
      await put('rentals/' + item.value.rental.id + '/confirmation', undefined, { acceptInsurance: signed.value });
      notice.value = 'Аренда №' + item.value.rental.id + ' подтверждена';
    }
    emit('refresh');
  });
}
</script>

<template>
  <template v-if="tab === 'equipment'">
    <div class="actions">
      <button class="primary" @click="item = {}; title = 'Новый узел'">Добавить узел</button>
      <button @click="publish()">Опубликовать кластер</button>
    </div>
    <section v-if="rows.length">
      <article v-for="r in rows" :key="r.id" class="line">
        <div>
          <strong>{{ r.gpu || r.cpu }}</strong>
          <small>Узел №{{ r.id }} • {{ r.ramGb }} ГБ ОЗУ</small>
          <small>{{ r.softwareEnvironment }}</small>
        </div>
        <button v-if="r.status === 'available'" @click="publish(r.id)">Опубликовать</button>
        <small v-else>{{ label(r.status) }}</small>
      </article>
    </section>
  </template>
  <template v-else>
    <form class="actions" @submit.prevent="show(id)">
      <input type="number" min="1" required v-model="id" placeholder="Номер аренды" aria-label="Номер аренды" />
      <button>Открыть</button>
    </form>
    <section v-if="rows.length">
      <button v-for="r in rows" :key="r.id" class="record" @click="show(r.id)">
        <span><strong>Аренда №{{ r.id }}</strong>
          <small>{{ interval.formatRange(new Date(r.startsAt), new Date(r.endsAt)) }} UTC</small></span>
        <span>{{ money(r.cost) }}<small>{{ label(r.status) }}</small></span>
        <ChevronRight aria-hidden="true" />
      </button>
    </section>
  </template>
  <Panel v-if="title" :title="title" @close="title = ''">
    <form v-if="title === 'Новый узел'" @submit.prevent="save">
      <label>Процессор<input required maxlength="128" v-model.trim="item.cpu" /></label>
      <label v-for="(name, key) in fields" :key="key">{{ name }}<input required type="number" min="1" v-model="item[key]" /></label>
      <label>Видеокарта<input maxlength="128" v-model.trim="item.gpu" /></label>
      <label v-if="item.gpu">Видеопамять, ГБ<input type="number" required min="1" v-model="item.videoMemoryGb" /></label>
      <label>Программная среда<input required maxlength="255" v-model.trim="item.softwareEnvironment" /></label>
      <button class="primary" :disabled="busy">Зарегистрировать</button>
    </form>
    <OfferForm v-else-if="tab === 'equipment'" :equipment-id="id" @saved="emit('refresh')" />
    <template v-else>
      <p>{{ label(item.rental.status) }} • {{ money(item.rental.cost) }}</p>
      <p>{{ date(item.rental.startsAt) }} – {{ date(item.rental.endsAt) }} UTC</p>
      <p>Узлы №{{ item.equipmentIds.join(', ') }}</p>
      <p>{{ item.rental.acceptedTerms }}</p>
      <h3 v-if="item.deposits.length">Залоги</h3>
      <p v-for="d in item.deposits" :key="d.id">{{ label(d.party) }} / {{ money(d.amount) }} / {{ label(d.status) }}</p>
      <h3 v-if="item.financialOperations.length">Операции счёта</h3>
      <p v-for="f in item.financialOperations" :key="f.id">{{ label(f.type) }} / {{ money(f.amount) }} / {{ label(f.status) }}</p>
      <form v-if="item.rental.providerId === actor && item.rental.status === 'pending'" @submit.prevent="save">
        <p>При подтверждении пройдут оплата и резервирование залогов. Ваш залог {{ money(item.estimatedDeposit) }}.</p>
        <label v-if="item.insurance" class="check"><input type="checkbox" required v-model="signed" />
          Согласен с условиями страхования. {{ item.insurance }}</label>
        <button class="primary" :disabled="busy">Подтвердить аренду</button>
      </form>
    </template>
  </Panel>
</template>
