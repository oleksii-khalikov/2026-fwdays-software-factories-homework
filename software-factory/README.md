# Software Factory

Прототип: GitHub Issue → черга SQLite → агент в одноразовому контейнері → незалежна перевірка → pull request → прибирання.

## Як це працює

1. Ви створюєте issue в репозиторії фабрики й додаєте мітку `factory`.
2. Фабрика визначає проєкт: мітка `project:<ключ>`, згадка `owner/repo` у тексті або єдиний налаштований проєкт. Вгадувати між кількома вона не буде.
3. Репозиторій клонується в `work/task-N` (bare, без файлів проєкту) і передається в контейнер як git bundle.
4. Claude Code виконує завдання без підтверджень і робить commit.
5. Фабрика забирає лише коміти, шукає в них токени й запускає `verify-command` **в іншому, чистому контейнері**.
6. Push і PR робить фабрика, причому рівно того SHA, який пройшов перевірку. Потім контейнери й теку видалено.

Мітки на issue: `factory:queued`, `factory:running`, `factory:done`, `factory:failed`. Щоб повторити завдання, знову додайте `factory`.

| Ситуація | Що робить фабрика |
|---|---|
| Перевірка не пройшла, немає змін, вичерпано час | Коментар із причиною, PR немає, контейнер лишається на 48 годин |
| Вичерпано ліміт підписки Claude | Завдання повертається в чергу, наступна спроба через годину |
| Фабрику перезапущено | Незавершені завдання починаються знову, наявний PR не дублюється |

## Запуск на Windows 11

Потрібні JDK 21, Maven, Git, Docker Desktop (Linux containers) і Claude Code.

1. Увімкніть Issues у репозиторії фабрики: **Settings → General → Features**. У форках вони вимкнені.
2. Створіть [fine-grained token](https://github.com/settings/personal-access-tokens/new) лише для репозиторію фабрики та цільових проєктів. Права: Contents, Issues, Pull requests = Read and write. Права Workflows не давайте, тоді агент не зможе змінити GitHub Actions.
3. Отримайте токен підписки: `claude setup-token`.
4. У PowerShell, у теці з цим README:

```powershell
Copy-Item secrets.properties.example secrets.properties   # впишіть обидва токени
docker build -t software-factory/java:21 docker
mvn spring-boot:run
```

Команда однакова для PowerShell, cmd, Git Bash і Linux. У Windows фабрика сама перемикає консоль на UTF-8, щоб кирилиця в логах читалася.

В IntelliJ IDEA запускайте `FactoryApplication`, а Working directory вкажіть на цю теку.

Проєкти, ліміти й дозволені автори налаштовуються в `src/main/resources/application.yml`.

## Тести

```powershell
mvn verify                             # без Docker
$env:FACTORY_E2E = "true"; mvn verify  # увесь шлях: справжні git і Docker, підмінені GitHub API і Claude
```

E2E можна запускати й під час роботи фабрики: тестові контейнери мають власні імена `software-factory-test-*` і видаляються після тестів. E2E доводить, зокрема, що дефект відхиляється, а правильна зміна проходить ту саму перевірку.

## Межі прототипу

- Вихідний трафік контейнера не обмежено. Агент бачить токен Claude (але не GitHub), тож давайте йому лише власні довірені репозиторії.
- `verify-command` запускає тести з гілки агента. Агент може послабити самі тести, тому їхній diff треба переглядати в PR.
- Немає Testcontainers, Android-емулятора, Antigravity CLI та кешу Maven.
- Одне завдання за раз. `max-parallel` можна збільшити, але під навантаженням це не перевірялося.
