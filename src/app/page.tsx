import type { ReactNode } from "react";

const features = [
  { icon: "📅", title: "Расписание", text: "Все уроки по дням и неделям: время, кабинет, учитель, текущий урок подсвечивается." },
  { icon: "📝", title: "Домашка", text: "Задания по датам сдачи. Отмечайте выполненное — галочка видна и в виджете." },
  { icon: "⭐", title: "Оценки", text: "Средний балл, оценки по предметам и последние отметки с цветовой шкалой." },
  { icon: "🧩", title: "Виджет", text: "Расписание на рабочем столе: сегодня или ближайший учебный день, кабинеты и ДЗ." },
  { icon: "🔄", title: "Автосинхронизация", text: "Обновление в фоне каждые 10 минут (даже при закрытом приложении) и по кнопке; вход через сайт или Госуслуги. Данные кэшируются — работает офлайн." },
  { icon: "🔐", title: "Надёжный вход", text: "Вход через официальную страницу Дневник.ру прямо в приложении, токен ловится сам." },
];

const fixes = [
  ["Токен не читался", "Токен достаётся из чего угодно: ссылки с #access_token=, JSON, «Bearer …», текста с пробелами и кавычками."],
  ["Токен отклоняется", "При 401 запрос автоматически повторяется со вторым способом передачи (?access_token=). Если сессия истекла — приложение само открывает вход и нажимает «Разрешить»."],
  ["Оценки и расписание грузятся не всегда", "Каждая неделя грузится и кэшируется отдельно, у запросов таймауты и 4 повтора с паузами, есть запасные адреса для оценок. Сбой одного запроса не стирает остальные данные."],
  ["Виджет пустой", "Виджет рисуется из кэша, поэтому всегда показывает последние данные и время обновления, а не пустоту."],
];

function Step({ n, children }: { n: number; children: ReactNode }) {
  return (
    <li className="flex gap-4">
      <span className="flex h-8 w-8 shrink-0 items-center justify-center rounded-full bg-gradient-to-br from-violet-500 to-sky-400 text-sm font-bold text-white">
        {n}
      </span>
      <span className="pt-1 text-slate-300">{children}</span>
    </li>
  );
}

export default function HomePage() {
  return (
    <main className="min-h-screen bg-gradient-to-b from-[#14152e] to-[#0a0b18] text-white">
      <div className="mx-auto max-w-5xl px-6 py-14">
        <header className="flex flex-col items-center text-center">
          <div className="flex h-24 w-24 items-center justify-center rounded-[28px] bg-gradient-to-br from-violet-500 to-indigo-900 text-5xl shadow-2xl shadow-violet-900/50">
            📖
          </div>
          <h1 className="mt-6 text-5xl font-bold tracking-tight">Дневник+</h1>
          <p className="mt-3 max-w-xl text-lg text-slate-300">
            Настоящее Android-приложение (APK) с виджетом: уроки, ДЗ, оценки и кабинеты из Дневник.ру в одном месте.
          </p>
          <div className="mt-8 flex flex-wrap justify-center gap-3">
            <a
              href="/download/apk"
              className="rounded-2xl bg-gradient-to-r from-violet-500 to-blue-500 px-8 py-4 text-lg font-semibold shadow-lg shadow-violet-900/40 transition hover:brightness-110"
            >
              ⬇ Скачать APK
            </a>
            <a
              href="/download/source"
              className="rounded-2xl border border-white/15 bg-white/5 px-6 py-4 text-lg font-medium text-slate-200 transition hover:bg-white/10"
            >
              Исходники (Android Studio)
            </a>
          </div>
          <p className="mt-3 text-sm text-slate-400">Android 8.0+ · около 50 КБ · без рекламы и сторонних сервисов</p>
        </header>

        <section className="mt-16 grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
          {features.map((f) => (
            <div key={f.title} className="rounded-3xl border border-white/10 bg-white/5 p-6">
              <div className="text-3xl">{f.icon}</div>
              <h3 className="mt-3 text-lg font-semibold">{f.title}</h3>
              <p className="mt-1 text-sm text-slate-300">{f.text}</p>
            </div>
          ))}
        </section>

        <section className="mt-16 grid gap-8 md:grid-cols-2">
          <div className="rounded-3xl border border-white/10 bg-white/5 p-8">
            <h2 className="text-2xl font-semibold">Как установить</h2>
            <ol className="mt-5 space-y-4">
              <Step n={1}>Скачайте APK на телефон кнопкой выше.</Step>
              <Step n={2}>Откройте файл. Если Android попросит — разрешите установку из этого источника.</Step>
              <Step n={3}>Запустите «Дневник+» и войдите в Дневник.ру (логин и пароль или Госуслуги).</Step>
              <Step n={4}>Вкладка «Ещё» → «Добавить виджет», либо долгое нажатие на рабочем столе → Виджеты.</Step>
            </ol>
          </div>
          <div className="rounded-3xl border border-white/10 bg-white/5 p-8">
            <h2 className="text-2xl font-semibold">Что исправлено</h2>
            <ul className="mt-5 space-y-4">
              {fixes.map(([t, d]) => (
                <li key={t}>
                  <div className="font-semibold text-sky-300">{t}</div>
                  <div className="text-sm text-slate-300">{d}</div>
                </li>
              ))}
            </ul>
          </div>
        </section>

        <section className="mt-8 rounded-3xl border border-amber-400/20 bg-amber-400/5 p-8">
          <h2 className="text-xl font-semibold text-amber-200">Если вход всё равно не проходит</h2>
          <p className="mt-2 text-sm text-slate-300">
            В приложении откройте «Ещё → Вставить токен вручную». Войдите на сайте Дневник.ру в браузере и откройте ссылку
            авторизации — после «Разрешить» адрес будет содержать <code className="rounded bg-black/30 px-1">access_token=…</code>.
            Вставьте сюда целиком всю ссылку — токен будет вырезан автоматически. В «Ещё» также видна диагностика последней ошибки.
          </p>
        </section>

        <footer className="mt-12 text-center text-xs text-slate-500">
          Неофициальное приложение. Пароль не сохраняется, данные хранятся только на вашем телефоне.
        </footer>
      </div>
    </main>
  );
}
