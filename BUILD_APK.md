# Сборка APK для Дневник+

В проект добавлен workflow GitHub Actions: `.github/workflows/android-apk.yml`.

1. Скопируйте обновлённые файлы проекта в репозиторий `ilya221221rr-sys/LESSON` (с сохранением папки `.github`).
2. Отправьте изменения в GitHub.
3. Откройте вкладку **Actions** в репозитории и выберите **Build Android APK**.
4. После успешной сборки откройте запуск workflow и скачайте артефакт **DnevnikPlus-debug-apk**.
5. Внутри ZIP будет `app-debug.apk` — его можно установить на Android.

Workflow собирает debug APK, подписанный стандартным debug-ключом. Это подходит для установки и тестирования, но не является подписанной production-сборкой для публикации в Google Play.
