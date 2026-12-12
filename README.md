# finance

Финансы, инвестиции и недвижимость. PostgreSQL.

## Запуск

Из этой папки (нужны Docker и Docker Compose):

```sh
docker compose up -d --build
```

Приложение: http://localhost:8081/
Swagger UI: http://localhost:8081/swagger-ui/index.html

Compose создаёт собственные сеть и тома. PostgreSQL доступен на localhost:5434.
Имя базы и пользователь: `finance`. Пароль задаётся через `FINANCE_DB_PASSWORD`
в локальном `.env`; значение по умолчанию `finance` предназначено для локального запуска.
Остановка: `docker compose down` (данные сохраняются в томах).

## Разработка

Требуется JDK 21 или новее. Maven Wrapper включён в проект.

```powershell
docker compose up -d finance-db
.\mvnw.cmd spring-boot:run
```

Для запуска в Linux/macOS используйте `sh ./mvnw spring-boot:run`.
Для сборки JAR выполните `.\mvnw.cmd package` в PowerShell или `sh ./mvnw package` в Linux/macOS.
Настройки подключения: `DB_URL`, `DB_USER`, `DB_PASSWORD`; порт приложения: `SERVER_PORT`.
По умолчанию схема создаётся Hibernate (`DDL_AUTO=update`), Liquibase выключен.
Миграции схемы сохранены в `src/main/resources/db/changelog`.

## Git

Папка готова для отдельного репозитория:

```sh
git init -b main
git add .
git commit -m "Initial commit"
```

Затем создайте пустой репозиторий на GitHub, добавьте его как `origin` и выполните `git push -u origin main`.
Локальные настройки, результаты сборки и данные исключены через `.gitignore`.

## Навигация

Кнопка «На главную» открывает адрес `HOME_URL` (по умолчанию http://localhost:8080/).

В Docker Compose задавайте переменные в `.env`, при запуске из IDE — в окружении процесса. Указывайте адреса, доступные браузеру пользователя. Для удалённого развёртывания замените localhost на публичные адреса.
