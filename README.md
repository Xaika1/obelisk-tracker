# Obelisk Tracker

Помощник для Idle Obelisk Miner: трекер прогресса по выгрузке EXPORTSTATS и автосбор Freebie Pack (плавающая панель поверх игры).

## Установка

Скачать `freebie_col.apk` из [последнего релиза](https://github.com/Xaika1/obelisk-tracker/releases/latest), установить, затем включить службу «Obelisk Tracker» в настройках специальных возможностей.

Программа для Linux (Arch, Omarchy): скачать `obelisk-tracker-*.pkg.tar.zst` из того же релиза и поставить `sudo pacman -U obelisk-tracker-*.pkg.tar.zst`, или собрать по `desktop/pkg/PKGBUILD`. Телефон подключается по QR-коду (Android 11+, «Отладка по Wi-Fi»), нужен пакет `android-tools`.

Новые версии приложение находит само: кнопка «Обновить до …» на главном экране.

## Данные игры

`web/data/game.json` собирается из [вики игры](https://shminer.miraheze.org) (CC BY-NC-SA 4.0): миры, зоны, руды, карты (цены позолоты, эффекты), дерево навыков; у каждого пункта — мир, где он открывается.

- `python3 data/collect.py <копия вики/_data> web/data/game.json` — пересобрать данные
- `web/data/exportstats.schema.json` — схема выгрузки EXPORTSTATS: имена полей, тип, длины массивов, без значений
- `python3 -m unittest discover -s data/tests` — тесты на настоящих выгрузках из игры: папка `../exports` или `OBELISK_EXPORTS`. Выгрузки в репозиторий не кладутся; в CI они приходят из секрета `OT_EXPORTS` (tar.gz в base64)

## Сборка

- `node --test web/test/*.test.js` — тесты интерфейса (переводы, разбор выгрузки, хранилище)
- `./gradlew :core:test` — логика сбора и распознавания, тесты на JVM без телефона
- APK собирается в GitHub Actions; релиз — тег `vX.Y`, совпадающий с `appVersionName` в `gradle.properties`
