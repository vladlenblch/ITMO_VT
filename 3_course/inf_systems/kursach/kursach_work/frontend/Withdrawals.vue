<script setup>
import { ChevronRight } from 'lucide-vue-next';
import { computed, onMounted, onUnmounted, ref } from 'vue';
import { actor, api, run, date, input, put, post, busy, label, notice } from './api';
import Panel from './Panel.vue';
import Period from './Period.vue';

const props = defineProps(['rows', 'openId']);
const emit = defineEmits(['refresh']);
const row = ref(), form = ref(), settlements = ref([]), current = ref(), proposal = ref();
const owner = computed(() => row.value?.status === 'submitted' && row.value.providerId === actor.value);
const now = ref(Date.now());
const expired = s => Date.parse(s.deadline) <= now.value;
const canMove = computed(() => !settlements.value.some(s => s.conflicting && s.change && !s.applied && !expired(s)));
const canSign = s => s.revision && !s.applied &&
  ((s.providerId === actor.value && !s.providerConfirmed) || (s.tenantId === actor.value && !s.tenantConfirmed));
const timer = setInterval(() => { if (form.value) now.value = Date.now(); }, 1000);
onUnmounted(() => clearInterval(timer));
onMounted(() => { if (props.openId) open(props.openId); });

function open(id) {
  run(async () => {
    const r = id && (props.rows.find(item => item.id === id) || await api('withdrawals/' + id));
    settlements.value = r ? await api('withdrawals/' + id + '/settlements') : [];
    now.value = Date.now();
    row.value = r;
    current.value = null;
    form.value = { from: r ? input(r.from) : '', to: r?.to ? input(r.to) : '', deadline: '' };
  });
}
function change(action, body) {
  if (action === 'cancellation' && !window.confirm('Отменить заявку?')) return;
  run(async () => {
    const path = action.startsWith('settlements/') ? action : 'withdrawals/' + row.value?.id + '/' + action;
    const result = row.value ? await put(path, body) : await post('withdrawals', body);
    notice.value = !row.value ? 'Создана заявка №' + result.id :
      result?.applied === false ? 'Согласие записано. Ожидается другая сторона.' : 'Изменения сохранены';
    emit('refresh');
  });
}
function refresh() {
  change('settlements', { deadline: form.value.deadline });
}
</script>

<template>
  <div class="actions"><button class="primary" @click="open()">Подать заявку</button></div>
  <section v-if="rows.length">
    <button v-for="r in rows" :key="r.id" class="record" @click="open(r.id)">
      <span><strong>Вывод узла №{{ r.equipmentId }}</strong><small>Заявка №{{ r.id }} с {{ date(r.from) }} UTC</small></span>
      <span>{{ label(r.status) }}</span><ChevronRight aria-hidden="true" />
    </button>
  </section>
  <Panel v-if="form" :title="row ? 'Заявка №' + row.id : 'Вывод оборудования'" @close="form = null">
    <form v-if="current" @submit.prevent="change('settlements/' + current + '/proposal', proposal)">
      <label>Изменение
        <select :value="proposal.kind" @change="proposal = { kind: $event.target.value }">
          <option v-for="k in ['shift_date', 'change_terms', 'replace_resources']" :key="k" :value="k">{{ label(k) }}</option>
        </select>
      </label>
      <Period v-if="proposal.kind === 'shift_date'" :value="proposal" />
      <label v-else-if="proposal.kind === 'change_terms'">Новые условия<input required v-model.trim="proposal.terms" />
        <small>Для вывода узла затем потребуется перенос или замена.</small>
      </label>
      <label v-else>Номер предложения для замены<input type="number" min="1" required v-model="proposal.offer" /></label>
      <button class="primary" :disabled="busy">Предложить изменение</button>
    </form>
    <template v-else>
      <p v-if="row">{{ row.reason }} • {{ date(row.from) }} – {{ row.to ? date(row.to) : 'бессрочно' }} UTC</p>
      <form v-if="!row || owner" @submit.prevent="canMove ? change('period', { ...form, to: form.to || null }) : refresh()">
        <template v-if="!row">
          <label>Номер узла<input required type="number" min="1" v-model="form.equipmentId" /></label>
          <label>Причина<input required v-model.trim="form.reason" /></label>
        </template>
        <template v-if="canMove">
          <label>Начало вывода, UTC<input required type="datetime-local" v-model="form.from" /></label>
          <label>Окончание, UTC (необязательно)<input type="datetime-local" :min="form.from" v-model="form.to" /></label>
        </template>
        <label>Срок согласования, UTC<input required type="datetime-local" v-model="form.deadline" /></label>
        <button v-if="canMove" :disabled="busy">{{ row ? 'Перенести период' : 'Подать заявку' }}</button>
        <button v-if="row" type="button" :disabled="!form.deadline || busy" @click="refresh">
          {{ settlements.some(s => s.conflicting && expired(s)) ? 'Продлить срок и проверить конфликты' : 'Проверить новые конфликты' }}
        </button>
      </form>
      <article v-for="s in settlements" :key="s.id">
        <strong>Аренда №{{ s.rentalId }}</strong>
        <p v-if="s.change">
          {{ label(s.change.kind) }} • {{ s.change.terms || s.change.offer || date(s.change.start) + ' – ' + date(s.change.end) + ' UTC' }}
        </p>
        <p v-if="s.applied">Изменения применены</p>
        <template v-if="s.conflicting && row.status === 'submitted'">
          <small v-if="expired(s)">Срок истёк. Владелец узла может продлить согласование.</small>
          <template v-else>
            <small>Согласование до {{ date(s.deadline) }} UTC</small>
            <p v-if="s.applied">Узел ещё занят. Требуется перенос или замена.</p>
            <p v-else-if="s.change">Согласия сторон {{ Number(s.tenantConfirmed) + Number(s.providerConfirmed) }} из 2</p>
            <div class="actions">
              <button v-if="actor === s.providerId" @click="proposal = { kind: 'shift_date' }; current = s.id">
                Предложить изменение
              </button>
              <button v-if="canSign(s)" @click="change('settlements/' + s.id + '/consent', { revision: s.revision })">
                Согласиться
              </button>
            </div>
          </template>
        </template>
        <small v-else-if="!s.conflicting">Конфликт устранён</small>
      </article>
      <div class="actions" v-if="owner">
        <button v-if="!settlements.some(s => s.conflicting)" class="primary" @click="change('confirmation')">Подтвердить вывод</button>
        <button class="danger" @click="change('cancellation')">Отменить заявку</button>
      </div>
    </template>
  </Panel>
</template>
