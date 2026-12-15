# Freebie Collector

Android-помощник для Idle Obelisk Miner: плавающая панель поверх игры, раз в минуту забирает Freebie Pack в магазине.

## Установка

Скачать `freebie_col.apk` из [последнего релиза](https://github.com/Xaika1/freebie_col/releases/latest), установить, затем включить службу «Freebie Collector» в настройках специальных возможностей.

Новые версии приложение находит само: кнопка «Обновить до …» на главном экране.

## Сборка

- `./gradlew :core:test` — логика сбора и распознавания, тесты на JVM без телефона
- APK собирается в GitHub Actions; релиз — тег `vX.Y`, совпадающий с `appVersionName` в `gradle.properties`
