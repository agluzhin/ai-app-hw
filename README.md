# Анализ тональности текста в Kubernetes

Итоговый проект по дисциплине «Оркестрация и контейнеризация», НИЯУ МИФИ. Spring Boot принимает русский и английский текст, вычисляет класс внутри пода и отдаёт JSON. Модель и размеченный корпус входят в образ. Для обработки запроса доступ в интернет не требуется.

## Запуск стенда

Нужны Docker, Java 17, Maven, kubectl, Minikube 1.37 и Helm 3. Docker Desktop должен быть запущен. На macOS инструменты можно установить командой `brew install minikube helm kubectl maven`. На Linux выберите сборку Minikube под архитектуру машины по [инструкции проекта](https://minikube.sigs.k8s.io/docs/start/).

```sh
git clone https://github.com/agluzhin/ai-app-hw.git
cd ai-app-hw
./scripts/deploy.sh
```

Скрипт создаёт профиль `tone-8192` с Kubernetes 1.34.0. Каждому из двух узлов заданы 4 CPU и 8192 МБ. На Mac для запуска использована отдельная ВМ Lima с 17 ГиБ памяти и Docker Engine. Затем скрипт включает Ingress и Metrics Server, собирает JAR и образ, загружает образ в узлы, применяет [манифесты](k8s/app.yaml) и устанавливает kube-prometheus-stack 72.6.2. Повторный запуск возвращает Deployment к исходному количеству реплик, после чего управление продолжает HPA.

### Выделенная ВМ на macOS

Если Docker Desktop выделено меньше памяти, тот же профиль можно запустить в отдельной ВМ Lima. Из корня проекта выполните команды в одном терминале. Конфигурация ВМ задаёт 8 виртуальных CPU и 17 ГиБ RAM.

```sh
limactl start -y infra/tonevm.yaml
export DOCKER_HOST="$(limactl list tonevm --format 'unix://{{.Dir}}/sock/docker.sock')"
./scripts/deploy.sh
```

## Запрос через Ingress

На macOS с драйвером Docker удобно пробросить порт контроллера. Команду держат в отдельном терминале. Заголовок Host выбирает правило Ingress.

```sh
kubectl --context tone-8192 -n ingress-nginx port-forward svc/ingress-nginx-controller 18080:80
```

```sh
curl -sG -H 'Host: tone.local' --data-urlencode 'text=отличный сервис' \
  http://127.0.0.1:18080/api/sentiment
python3 tests/acceptance.py
```

Результат первого запроса — `{"sentiment":"positive"}`. Другие классы — `negative` и `neutral`. Отсутствующий, пустой, пробельный или слишком длинный параметр даёт HTTP 400. Лимит составляет 2048 кодовых единиц UTF-16. Для отдельной проверки внешнего адреса Service запустите `minikube -p tone-8192 tunnel`, дождитесь EXTERNAL-IP в `kubectl -n tone get svc tone` и обратитесь по этому адресу на порт 8080. Port-forward на Ingress проверяет маршрутизацию по пути и имени хоста.

## Модель

[Classifier.java](src/main/java/ru/mephi/tone/Classifier.java) обучает мультиномиальный наивный байесовский классификатор при запуске на [36 фразах](src/main/resources/train.tsv). Классы равновероятны. Для известных токенов модель суммирует логарифмы условных вероятностей со сглаживанием Лапласа. Результат при полном отсутствии знакомых слов или при равенстве лучших оценок — neutral. Корпус учебный, контрольные фразы частично повторяют его лексику. Результат на них характеризует работу примера, а не качество классификации произвольных отзывов.

## Метрики и нагрузка

```sh
kubectl --context tone-8192 -n monitoring port-forward svc/prometheus-grafana 13000:80
# В другом терминале
kubectl --context tone-8192 -n monitoring port-forward svc/prometheus-kube-prometheus-prometheus 19090:9090
```

Панель открывается по адресу `http://127.0.0.1:13000/d/tone-lab/tone`. Имя пользователя — admin, пароль хранится в Secret `prometheus-grafana`, поле `admin-password` в кодировке Base64. В Prometheus страница `/targets` показывает отдельную цель для каждого готового пода. [ServiceMonitor](monitoring/service-monitor.yaml) опрашивает Actuator раз в 10 секунд. [Панель](monitoring/dashboard.json) строит интенсивность по классам, p95 обработки HTTP, число доступных реплик и расход CPU. Окно rate — одна минута. При отсутствии запросов p95 может быть пустым.

```sh
kubectl --context tone-8192 -n tone get hpa -w
# Через уже открытый порт Ingress, в другом терминале
python3 scripts/load.py --workers 12 --seconds 150
kubectl --context tone-8192 -n tone describe hpa tone
```

У пода запрошено 100m CPU, цель HPA — 60% от запроса. Это в среднем 60m на под, а не 60% узла. Диапазон — от трёх до шести реплик. HPA получает ресурсные метрики от Metrics Server независимо от Prometheus. После остановки нагрузки контроллер учитывает 60-секундное окно стабилизации и период обновления метрик.

## Контейнер отдельно

```sh
mvn package
docker build -t mephi-tone:1.0 .
docker run --rm -p 127.0.0.1:18080:8080 mephi-tone:1.0
```

В первом этапе [Dockerfile](Dockerfile) jlink собирает Java runtime. В итоговом слое лежат JRE и JAR, процесс работает с UID 10001. Размер передаваемого образа показывает `docker image inspect --format '{{.Size}}' mephi-tone:1.0` на использованном хранилище containerd. Распакованный объём можно проверить отдельно через `docker export КОНТЕЙНЕР | wc -c`. В Docker Desktop столбец DISK USAGE суммирует хранение упакованного и распакованного содержимого.

## Результаты испытаний

| Проверка | Наблюдение |
|---|---|
| Размер ARM64-образа на узле Minikube | 96,6 МБ |
| Классификация | 17 из 18 контрольных фраз совпали с разметкой. Ошибка — `broken package` |
| Маршрутизация | 12 запросов через Ingress распределились между тремя подами как 2, 5 и 5 |
| Нагрузка | 12 соединений за 150 секунд получили 764 231 ответ HTTP 200 |
| HPA | В 05:53:39 UTC готовы три пода, в 05:54:30 — шесть, в 05:58:12 — снова три |
| Мониторинг | При шести готовых репликах срез Prometheus показал суммарно 4542 запроса/с и серверный p95 около 0,95 мс |

[Исходная выборка HPA](evidence/hpa.csv), [ответы генератора](evidence/load.log), [журнал балансировки](evidence/balance.log), [значения четырёх панелей](evidence/panel-values.json). Нагрузочные данные относятся к профилю `tone-lab` с 3072 МБ на узел, испытанному 6 декабря 2026 года. Профиль `tone-8192` проверен отдельно. [Параметры запуска и фактические ограничения узлов](evidence/infra-8192.txt).

## Материалы

- [Отчёт, PDF](docs/report.pdf) с вложениями `protocols.pdf` и `evidence.zip`.
- [Приложение А. Полные протоколы испытаний](docs/protocols.pdf) для просмотра в браузере.
- [Презентация, PDF](docs/slides.pdf)
- [Снимки, вывод команд и логи испытаний](evidence/)
- [Манифесты приложения](k8s/) и [конфигурация мониторинга](monitoring/)

Остановка стенда с сохранением профиля — `minikube stop -p tone-8192`.
