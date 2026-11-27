# Копилка — умный трекер расходов и личного бюджета

**Копилка** — Android-приложение на Kotlin и Jetpack Compose для учёта личных трат, контроля месячного бюджета и получения персональных советов по экономии с помощью AI.

---

## Возможности

- **Обзор бюджета и аналитика**
  - Карточка остатка на месяц с прогресс-баром расхода бюджета.
  - Интерактивная кольцевая диаграмма расходов по категориям.
  - Быстрый фильтр периодов (*Сегодня*, *Неделя*, *Месяц*, *Все*).

- **Автоучёт банковских операций**
  - **Автоматический перехват пуш-уведомлений** от банковских приложений (через `NotificationListenerService` — включается по желанию в настройках автоучёта).
  - **Импорт через «Поделиться»** из SMS, банковских приложений и буфера обмена.
  - Встроенный парсер распознаёт суммы, валюты, магазины и категории для популярных банков: *Сбер, Т-Банк, Альфа-Банк, ВТБ, Ozon Банк, Яндекс Пэй, Райффайзен, Газпромбанк, Совкомбанк, Почта Банк, МТС Банк* и др.
  - Умное распределение по категориям (Продукты, Кафе и рестораны, Транспорт, Покупки, Подписки, Дом, Здоровье, Развлечения, Прочее).

- **AI-помощник по экономии**
  - Персональные рекомендации по оптимизации бюджета на базе **Firebase AI Logic (Gemini)** с учётом реальной структуры ваших трат.
  - Интерактивные вопросы и ответы о вашем бюджете.

- **Облачная синхронизация и безопасность**
  - Вход через Google аккаунт (**Jetpack Credential Manager** + **Firebase Auth**).
  - Хранение трат и лимитов в **Cloud Firestore** с изоляцией данных по пользователю (`firestore.rules`).
  - Защита запросов через **Firebase App Check**.

---

## Стек технологий

- **Язык и UI:** Kotlin, Jetpack Compose, Material Design 3
- **Архитектура:** MVVM, StateFlow, Coroutines
- **Backend и AI:** Firebase Authentication, Cloud Firestore, Firebase AI Logic, Firebase App Check
- **Шрифты:** Manrope, Inter
- **Тестирование:** JUnit 4, Robolectric, Firestore Rules Emulator Tests

---

## Сборка и релизы

### Автоматическая сборка APK в GitHub Releases

В репозитории настроен workflow [`.github/workflows/android-release.yml`](.github/workflows/android-release.yml):

1. Перейдите во вкладку **Actions** → **Build & Release APK** и нажмите **Run workflow** (либо создайте тег, например `v1.0.0`).
2. GitHub Actions соберёт установочный файл `Kopilka-*.apk` и автоматически опубликует его в разделе **Releases**.

### Локальная сборка

Требуется JDK 17+, Android SDK (API 36) и Gradle 9.3.1:

```bash
base64 -d debug.keystore.base64 > debug.keystore
gradle :app:testDebugUnitTest --tests "com.example.BankNotificationParserTest"
gradle :app:assembleDebug
```

Готовый APK появится по пути:
`app/build/outputs/apk/debug/app-debug.apk`
