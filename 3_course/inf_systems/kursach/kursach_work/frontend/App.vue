<script setup>
import { ref, watch, computed, nextTick } from 'vue';
import { ChevronsUpDown, LayoutGrid, CalendarDays, Server, Network, ArrowUpFromLine, Bell,
  ChevronLeft, ChevronRight, RefreshCw, Search } from 'lucide-vue-next';
import { actor, api, run, error, notice, busy, put, date } from './api';
import Catalog from './Catalog.vue';
import Resources from './Resources.vue';
import Clusters from './Clusters.vue';
import Withdrawals from './Withdrawals.vue';
import Panel from './Panel.vue';

const tabs = {
  catalog: ['Каталог', LayoutGrid], rentals: ['Аренды', CalendarDays, Resources],
  equipment: ['Оборудование', Server, Resources, 'Узлы'], clusters: ['Кластеры', Network, Clusters],
  withdrawals: ['Вывод', ArrowUpFromLine, Withdrawals], notifications: ['Уведомления', Bell, null, 'События'],
};
const filters = {
  catalog: { all: 'Все', gpu: 'Видеокарты', cpu: 'Процессоры', cluster: 'Кластеры' },
  rentals: { tenant: 'Арендую', provider: 'Сдаю' },
};
const selected = ref({ catalog: 'all', rentals: 'tenant' });
const links = { rental: ['rentals', 'Аренда'], cluster: ['clusters', 'Кластер'], withdrawal_request: ['withdrawals', 'Заявка'] };
const tab = ref('catalog'), openId = ref(), navigation = ref(), account = ref(), switching = ref(false);
const title = computed(() => ({ catalog: 'Каталог мощностей', withdrawals: 'Вывод оборудования' }[tab.value] ?? tabs[tab.value][0]));
const rows = ref([]), loading = ref(false), failure = ref(''), more = ref(false);
const pages = ref({}), page = computed(() => pages.value[tab.value] ?? 0), positions = new Map();
const offerId = ref(), q = ref(''), size = 10;
let generation = 0;

history.scrollRestoration = 'manual';
function route() {
  const [name, id] = location.hash.slice(1).split('/');
  if (!loading.value && !failure.value) positions.set(tab.value, window.scrollY);
  tab.value = Object.hasOwn(tabs, name) ? name : 'catalog';
  openId.value = Number(id) || undefined;
  if (openId.value) history.replaceState(null, '', '#' + tab.value);
  error.value = notice.value = '';
  window.scrollTo(0, 0);
  load();
}
window.onhashchange = route;
route();

watch([navigation, tab], ([nav], _, cleanup) => {
  const active = nav?.querySelector('[aria-current]');
  if (!active) return;
  const observer = new ResizeObserver(() => {
    nav.style.setProperty('--center', active.offsetLeft + active.offsetWidth / 2 + 'px');
    nav.style.setProperty('--tab-width', active.offsetWidth + 'px');
  });
  observer.observe(nav);
  observer.observe(active);
  cleanup(() => observer.disconnect());
}, { flush: 'post' });

async function load() {
  const request = ++generation;
  loading.value = true;
  failure.value = '';
  const params = { page: page.value, size, previewNext: true };
  if (tab.value === 'catalog') Object.assign(params, { kind: selected.value.catalog, q: q.value });
  if (tab.value === 'rentals') params.role = selected.value.rentals;
  if (tab.value === 'equipment') params.ownerId = actor.value;
  try {
    const data = await api(tab.value, params);
    if (request !== generation) return;
    more.value = data.length > size;
    rows.value = data.slice(0, size);
  } catch (e) {
    if (request === generation) failure.value = e.message;
  } finally {
    if (request === generation) {
      loading.value = false;
      await nextTick();
      if (request === generation) {
        openId.value = undefined;
        if (positions.has(tab.value)) window.scrollTo(0, positions.get(tab.value));
        positions.delete(tab.value);
      }
    }
  }
}
function paginate(n = 0) {
  pages.value[tab.value] = n;
  window.scrollTo(0, 0);
  load();
}
function change() {
  run(async () => {
    await api('participants/' + account.value);
    switching.value = false;
    if (actor.value === account.value) return;
    localStorage.actor = actor.value = account.value;
    positions.clear();
    pages.value = {};
    offerId.value = undefined;
    q.value = '';
    selected.value = { catalog: 'all', rentals: 'tenant' };
    paginate();
  });
}
function read(row) {
  run(async () => {
    await put('notifications/' + row.id + '/read');
    row.readAt = Date.now();
  });
}
function retire(element) {
  element.inert = true;
  element.querySelector('dialog[open]')?.close();
}
</script>

<template>
  <a href="#content" class="skip" @click.prevent="$refs.content.focus()">К содержанию</a>
  <aside>
    <a class="brand" href="#catalog">
      <svg viewBox="0 0 32 32" aria-hidden="true"><path fill="currentColor" d="M1 23 11 4h6L7 23zm8 4L21 4h6L15 27zm10 0 9-17 3 6-6 11z" /></svg>
      Узел
    </a>
    <nav ref="navigation">
      <a v-for="([name, Icon, , short], key) in tabs" :key="key" :href="'#' + key" :aria-label="name"
         :aria-current="key === tab ? 'page' : null">
        <component :is="Icon" aria-hidden="true" /><span>{{ name }}</span><span class="short">{{ short || name }}</span>
      </a>
    </nav>
    <button class="account" aria-label="Сменить участника" @click="account = actor; switching = true" :disabled="busy">
      <span>{{ actor }}</span>Участник<ChevronsUpDown aria-hidden="true" />
    </button>
  </aside>
  <Panel v-if="switching" title="Сменить участника" @close="switching = false">
    <form @submit.prevent="change">
      <label>Номер участника<input autofocus type="number" min="1" required v-model="account" name="actor" /></label>
      <button class="primary" :disabled="busy">Выбрать</button>
    </form>
  </Panel>
  <div class="screens">
    <Transition name="screen" @before-leave="retire">
      <main :key="tab" :class="tab" ref="content" tabindex="-1">
        <header>
          <h1>{{ title }}</h1>
          <form v-if="tab === 'catalog'" class="search" @submit.prevent="paginate()">
            <button aria-label="Найти"><Search /></button>
            <input type="search" name="q" v-model="q" @search="!q && paginate()" aria-label="Поиск по каталогу" placeholder="Модель, ПО или номер…" />
          </form>
          <button @click="load" aria-label="Обновить список" :disabled="busy"><RefreshCw /></button>
        </header>
        <div v-if="filters[tab]" class="filters" :data-kind="selected[tab]">
          <button v-for="(name, id) in filters[tab]" :key="id" :aria-pressed="selected[tab] === id" :aria-label="name"
            @click="selected[tab] = id; paginate()">
            <span>{{ name }}</span><span class="short">{{ { gpu: 'GPU', cpu: 'CPU' }[id] || name }}</span>
          </button>
        </div>
        <p class="bad" role="alert" v-if="failure || (error && tab !== 'catalog' && !switching)">{{ failure || error }}</p>
        <p role="status" v-if="notice">{{ notice }}</p>
        <div v-if="loading" class="skeleton" role="status" :aria-label="'Загружается раздел «' + title + '»'">
          <div aria-hidden="true"><div v-for="i in 6" :key="i" class="placeholder"></div></div>
          <div v-if="tab === 'catalog'" class="preview" aria-hidden="true"></div>
        </div>
        <template v-else-if="!failure">
          <Catalog v-if="tab === 'catalog'" :rows="rows" :offer-id="offerId" @select="offerId = $event" @refresh="paginate()" />
          <component v-else-if="tabs[tab][2]" :is="tabs[tab][2]" :rows="rows" :tab="tab" :open-id="openId" @refresh="load" />
          <section v-else-if="rows.length">
            <article v-for="n in rows" :key="n.id">
              <small>{{ date(n.createdAt) }} UTC</small>
              <p>{{ n.text }}</p>
              <div class="actions">
                <a v-if="links[n.objectType]" :href="'#' + links[n.objectType][0] + '/' + n.objectId">
                  {{ links[n.objectType][1] }} №{{ n.objectId }}
                </a>
                <button v-if="!n.readAt" :disabled="busy" @click="read(n)">Отметить прочитанным</button>
              </div>
            </article>
          </section>
          <p v-if="!rows.length">{{ page ? 'Больше записей нет' : tab === 'catalog'
            ? 'Ничего не найдено. Измените запрос или фильтр.' : 'Здесь пока нет записей.' }}</p>
        </template>
        <footer v-if="!loading && !failure && (page || more)">
          <button :disabled="!page" @click="paginate(page - 1)" aria-label="Назад"><ChevronLeft /></button>
          Страница {{ page + 1 }}
          <button :disabled="!more" @click="paginate(page + 1)" aria-label="Далее"><ChevronRight /></button>
        </footer>
      </main>
    </Transition>
  </div>
</template>
