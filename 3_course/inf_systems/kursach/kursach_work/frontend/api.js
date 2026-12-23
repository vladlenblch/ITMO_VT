import { ref } from 'vue'

export const actor = ref(Number(localStorage.actor) || 2)
export const error = ref('')
export const busy = ref(false)
export const notice = ref('')
export const date = (value) =>
  new Date(value).toLocaleString('ru-RU', { dateStyle: 'short', timeStyle: 'short', timeZone: 'UTC' })
export const input = (value) => new Date(value).toISOString().slice(0, 16)
export const period = () => {
  const hour = 3600000
  const start = (Math.floor(Date.now() / hour) + 25) * hour
  return { start: input(start), end: input(start + hour) }
}
export const money = (n) => Number(n).toLocaleString('ru-RU') + ' ₽'
const labels = {
  done: 'Выполнено',
  failed: 'Ошибка',
  unavailable: 'Недоступно',
  dissolved: 'Распущен',
  returned: 'Возвращено',
  forfeited: 'Удержано',
  deposit_return: 'Возврат залога',
  deposit_forfeit: 'Удержание залога',
  insurance_compensation: 'Страховое возмещение',
  income_payout: 'Выплата дохода',
  pending: 'Ожидает подтверждения',
  confirmed: 'Подтверждена',
  active: 'Активно',
  completed: 'Завершено',
  cancelled: 'Отменено',
  submitted: 'На рассмотрении',
  proposed: 'На согласовании',
  rejected: 'Отклонено',
  held: 'Заблокировано',
  tenant: 'Арендатор',
  provider: 'Провайдер',
  available: 'Доступно',
  withdrawn: 'Выведено',
  rental_payment: 'Оплата аренды',
  deposit_hold: 'Резерв залога',
  shift_date: 'Перенос дат',
  change_terms: 'Изменение условий',
  replace_resources: 'Замена ресурсов',
}
export const label = (key) => labels[key] ?? key

export async function api(path, params = {}, body, method = 'GET') {
  const url = '/api/' + path + '?' + new URLSearchParams({ actorId: actor.value, ...params })
  const response = await fetch(url, {
    method,
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body, (key, v) =>
      typeof v === 'string' &&
      /^\d{4}-\d\d-\d\dT\d\d:\d\d$/.test(v) &&
      ['start', 'end', 'from', 'to', 'deadline'].includes(key)
        ? v + ':00Z'
        : v,
    ),
  })
  const data = await response.text()
  if (!response.ok) {
    const message = {
      400: 'Проверьте поля и даты',
      403: 'У участника нет прав на это действие',
      404: 'Запись не найдена',
      409: 'Условия изменились или ресурс занят',
      500: 'Ошибка сервера',
    }[response.status]
    let detail
    if (response.status < 500 && response.headers.get('content-type')?.includes('json')) detail = JSON.parse(data).detail
    throw Error(/[А-Яа-я]/.test(detail) ? detail : message || 'Запрос не выполнен. Повторите попытку.')
  }
  return data ? JSON.parse(data) : null
}

export async function run(action) {
  if (busy.value) return
  busy.value = true
  error.value = notice.value = ''
  try {
    await action()
  } catch (e) {
    error.value = e instanceof TypeError ? 'Не удалось получить данные. Обновите страницу.' : e.message
  } finally {
    busy.value = false
  }
}
export const post = (path, body) => api(path, {}, body, 'POST')
export const put = (path, body, params) => api(path, params, body, 'PUT')
