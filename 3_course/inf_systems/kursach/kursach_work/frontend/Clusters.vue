<script setup>
import { ChevronRight } from 'lucide-vue-next';
import { ref, computed, onMounted } from 'vue';
import { actor, api, post, put, run, busy, notice, period, input, date, label } from './api';
import Panel from './Panel.vue';
import Period from './Period.vue';

const props = defineProps(['rows', 'openId']);
const emit = defineEmits(['refresh']);
const title = ref(''), number = ref(), detail = ref(), draft = ref();
const cluster = computed(() => detail.value?.cluster);
const base = computed(() => 'clusters/' + cluster.value.id);
const own = computed(() => cluster.value.initiatorId === actor.value);
const waiting = computed(() => detail.value.members.filter(m => !m.consents.includes(m.owner)));
const total = computed(() => [...draft.value.nodes.map(n => n.share), ...Object.values(draft.value.shares ?? {})]
  .reduce((sum, n) => sum + Number(n), 0));
const fresh = () => ({ ...period(), equipment: null, share: 50 });
const convert = n => ({ equipment: n.equipment, start: input(n.start), end: input(n.end), share: n.share });

onMounted(() => { if (props.openId) open(props.openId); });
function open(id) {
  run(async () => {
    detail.value = await api('clusters/' + id);
    title.value = 'Кластер №' + id;
  });
}
function create(revise = false) {
  if (!revise) detail.value = null;
  draft.value = {
    nodes: revise ? detail.value.members.map(convert) : [fresh(), fresh()],
    terms: { ...cluster.value?.terms },
    editing: revise,
  };
  title.value = revise ? 'Изменить состав' : 'Новый кластер';
}
function join(proposal) {
  const { members, publishedPeriod } = detail.value;
  const node = proposal ? convert(proposal.node) : fresh();
  if (!proposal) {
    const start = publishedPeriod ? Date.parse(publishedPeriod.start) : Math.max(Date.now(), ...members.map(m => Date.parse(m.start)));
    const end = publishedPeriod ? Date.parse(publishedPeriod.end) : Math.min(...members.map(m => Date.parse(m.end)));
    node.start = input(start);
    node.end = input(Math.ceil(end / 60000) * 60000);
  }
  draft.value = {
    nodes: [node], editing: proposal,
    terms: { ...(proposal ?? cluster.value).terms },
    shares: proposal ? { ...proposal.shares } : Object.fromEntries(members.map(m => [m.id, m.share])),
  };
  title.value = 'Присоединение';
}
function change(path, body, send = put) {
  if (/cancellation|rejection/.test(path) && !window.confirm('Отменить предложение?')) return;
  run(async () => {
    const result = await send(path, body);
    notice.value = result?.applied === false ? 'Согласие записано. Ожидаются остальные участники.'
      : result?.cluster ? 'Кластер №' + result.cluster.id + ' обновлён' : 'Изменения сохранены';
    emit('refresh');
  });
}
function submit() {
  const { terms, nodes, shares, editing } = draft.value;
  if (!shares) return change(editing ? base.value + '/draft' : 'clusters', { terms, nodes }, editing ? put : post);
  if (!editing) return change(base.value + '/join-proposals', { node: nodes[0], shares, terms }, post);
  const { start, end, share } = nodes[0];
  change('join-proposals/' + editing.id, { start, end, share, terms, shares, revision: editing.revision });
}
</script>

<template>
  <form class="actions" @submit.prevent="open(number)">
    <button class="primary" type="button" @click="create()">Создать кластер</button>
    <input type="number" min="1" v-model="number" required aria-label="Номер кластера" placeholder="Номер кластера" />
    <button>Открыть</button>
  </form>
  <section v-if="rows.length">
    <button v-for="c in rows" :key="c.id" class="record" @click="open(c.id)">
      <span><strong>Кластер №{{ c.id }}</strong><small>Инициатор №{{ c.initiatorId }}</small></span>
      <span>{{ c.status === 'active' ? 'Активен' : label(c.status) }}</span><ChevronRight aria-hidden="true" />
    </button>
  </section>
  <Panel v-if="title" :title="title" @close="title = ''; draft = null">
    <form v-if="draft" @submit.prevent="submit">
      <label>Ответственность<input required v-model.trim="draft.terms.responsibility" /></label>
      <label>Распределение дохода<input required v-model.trim="draft.terms.income" /></label>
      <p v-if="draft.shares && detail.publishedPeriod">
        Период должен покрывать опубликованное расписание до {{ date(detail.publishedPeriod.end) }} UTC.
      </p>
      <article v-for="(node, i) in draft.nodes" :key="i">
        <div class="pair">
          <label>Номер узла
            <input type="number" required min="1" :readonly="!!(draft.shares && draft.editing)" v-model="node.equipment" />
          </label>
          <label>Доля, %<input type="number" required min=".01" max="100" step=".01" v-model="node.share" /></label>
        </div>
        <Period :value="node" />
        <button type="button" v-if="draft.nodes.length > 2" @click="draft.nodes.splice(i, 1)">Убрать узел</button>
      </article>
      <template v-if="draft.shares">
        <label v-for="m in detail.members" :key="m.id">Новая доля узла №{{ m.equipment }}, %
          <input type="number" required min=".01" max="100" step=".01" v-model="draft.shares[m.id]" />
        </label>
      </template>
      <button v-else type="button" @click="draft.nodes.push(fresh())">Добавить узел</button>
      <p>Сумма долей {{ total.toFixed(2) }} из 100 %</p>
      <button class="primary" :disabled="busy || Math.abs(total - 100) > 0.0001">
        {{ draft.editing ? 'Сохранить и сбросить согласия' : 'Отправить на согласование' }}
      </button>
    </form>
    <template v-else>
      <p>{{ cluster.terms.responsibility }}</p>
      <p>{{ cluster.terms.income }}</p>
      <article v-for="m in detail.members" :key="m.id">
        <b>Узел №{{ m.equipment }} / {{ m.share }} %</b> • Владелец №{{ m.owner }}
        <small>{{ date(m.start) }} – {{ date(m.end) }} UTC</small>
        <small v-if="detail.revision">{{ waiting.includes(m) ? 'Ожидает согласия' : 'Согласовано' }}</small>
      </article>
      <div class="actions" v-if="detail.revision">
        <button v-if="waiting.some(m => m.owner === actor)" @click="change(base + '/consent', { revision: detail.revision })">
          Согласиться
        </button>
        <button v-if="own" @click="create(true)">Изменить</button>
        <button v-if="own && !waiting.length" class="primary" @click="change(base + '/activation')">Активировать</button>
        <button class="danger" @click="change(base + '/cancellation', { revision: detail.revision })">Отменить создание</button>
      </div>
      <template v-if="cluster.status === 'active'">
        <button v-if="!detail.joinPending" class="primary" @click="join()">Предложить свой узел</button>
        <p v-else>Идёт согласование присоединения узла.</p>
        <article v-for="j in detail.joins" :key="j.id">
          <strong>Узел №{{ j.node.equipment }} / {{ j.node.share }} %</strong>
          <small>{{ label(j.status) }} / {{ date(j.node.start) }} – {{ date(j.node.end) }} UTC</small>
          <p>{{ j.terms.responsibility }} • {{ j.terms.income }}</p>
          <p v-for="m in detail.members.filter(m => m.id in j.shares)" :key="m.id">
            Узел №{{ m.equipment }} — {{ j.shares[m.id] }} %
          </p>
          <small>Согласия {{ j.consents.length }} из {{ j.requiredOwners.length }}</small>
          <div class="actions" v-if="j.status === 'proposed'">
            <button v-if="j.requiredOwners.includes(actor) && !j.consents.includes(actor)"
                    @click="change('join-proposals/' + j.id + '/consent', { revision: j.revision })">
              Согласиться
            </button>
            <button v-if="j.ownerId === actor" @click="join(j)">Изменить</button>
            <button @click="change('join-proposals/' + j.id + '/rejection', { revision: j.revision })">Отклонить</button>
          </div>
        </article>
      </template>
    </template>
  </Panel>
</template>
