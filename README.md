# Практическая работа №8. Микросервисная система доставки канцелярии

Spring Boot, Java 17, Spring Cloud Gateway, Eureka, Config Server, Keycloak, RabbitMQ и три отдельные базы PostgreSQL. Order Service продолжает сценарий заказа из практики №5. Delivery Service использует реактивный журнал статусов и SSE из практики №7.

## Архитектура

```mermaid
flowchart LR
    Client["Клиент"] --> Proxy["Traefik"]
    Proxy -->|OAuth2| IdP["Keycloak"]
    Proxy -->|REST и SSE| Gateway["Spring Cloud Gateway"]
    Gateway -->|lb://supplier-service| Supplier["Supplier Service"]
    Gateway -->|lb://order-service| Order["Order Service"]
    Gateway -->|lb://delivery-service| Delivery["Delivery Service"]
    Gateway -.-> Registry["Eureka"]
    Supplier -.-> Registry
    Order -.-> Registry
    Delivery -.-> Registry
    Gateway -.-> Config["Config Server → Git"]
    Supplier -.-> Config
    Order -.-> Config
    Delivery -.-> Config
    Order -->|"RestClient · проверка товара"| Supplier
    Order -->|"Feign · доставка по номеру заказа"| Delivery
    Order -->|"OrderCreated"| Rabbit["RabbitMQ"]
    Rabbit -->|"delivery.order-created"| Delivery
    Supplier --> SuppliersDb[("PostgreSQL suppliers")]
    Order --> OrdersDb[("PostgreSQL orders и outbox")]
    Delivery --> DeliveriesDb[("PostgreSQL deliveries и журнал")]
```

- **Supplier Service** владеет каталогом, ценой и признаком доступности товара. Начальные товары 101 и 102 доступны, товар 103 недоступен.
- **Order Service** проверяет товар через `RestClient`, рассчитывает сумму и в одной транзакции сохраняет заказ и запись `order_outbox`. Публикатор берёт по одному событию с `FOR UPDATE SKIP LOCKED` и отмечает отправку после подтверждения RabbitMQ и проверки маршрутизации.
- **Delivery Service** читает `OrderCreated`. Ограничение `UNIQUE(order_id)` и `ON CONFLICT DO NOTHING` позволяют повторно принять сообщение без второй доставки. Доставка и первый статус сохраняются в одной транзакции R2DBC. При последующем изменении статуса проверяется версия записи.
- **RabbitMQ** направляет постоянные сообщения из `orders.events` с ключом `order.created` в очередь `delivery.order-created`. Ошибки обработки после допустимых повторов отправляются в `delivery.order-created.dead`. Событие содержит `eventId`, `orderId` и адрес. `X-Request-ID` передаётся в заголовке AMQP и логируется в Gateway, Supplier, Order и Delivery.
- **Traefik** принимает внешние запросы. **Gateway** проверяет JWT с issuer и audience, маршрутизирует только публичные API и выбирает экземпляр через Eureka и Spring Cloud LoadBalancer. **Config Server** отдаёт версию конфигурации из Git. В Docker образе использован локальный Git-репозиторий с файлами каталога `config/`.
- **Отказ Supplier Service** приводит к ограниченному ожиданию и одному повтору подходящего GET. После трёх последовательных провалов открывается Circuit Breaker. Чтение существующих заказов остаётся доступным.

## Запуск

Из каталога `practice-08`:

```sh
docker compose up --build
```

API и OAuth2 доступны через `http://localhost:8188`. Панель RabbitMQ — `http://localhost:15688`, учебные значения `practice8` и `practice8-local`. Для другого внешнего порта поменяйте вместе `HTTP_PORT` и `PUBLIC_URL` по примеру `.env.example`. Compose публикует только порты Traefik и панели RabbitMQ на loopback. У каждой БД и брокера свой именованный том.

Получение учебного OAuth2-токена с помощью `curl` и Python 3:

```sh
token=$(curl -fsS http://localhost:8188/auth/realms/practice8/protocol/openid-connect/token \
  -d grant_type=client_credentials -d client_id=practice8-demo -d client_secret=practice8-demo-local \
  | python3 -c 'import json,sys; print(json.load(sys.stdin)["access_token"])')

curl -fsS http://localhost:8188/api/orders \
  -H "Authorization: Bearer $token" -H "X-Request-ID: order-demo-1" \
  -H "Content-Type: application/json" \
  -d '{"productId":101,"quantity":2,"address":"Москва, учебный адрес"}'
```

| Маршрут через Gateway | Назначение |
|---|---|
| `GET /api/suppliers`, `GET /api/suppliers/products` | Список поставщиков и каталог |
| `POST /api/orders`, `GET /api/orders`, `GET /api/orders/{id}` | Создание и чтение заказа |
| `GET /api/orders/{id}/delivery` | Чтение доставки по номеру заказа через Feign |
| `GET /api/deliveries`, `GET /api/deliveries/{id}` | Чтение доставок |
| `PUT /api/deliveries/{id}` | Следующий статус, например `{"status":"ACCEPTED"}` |
| `GET /api/deliveries/{id}/stream` | SSE с историей и новыми событиями до `DELIVERED` |
| `GET /actuator/health` | Состояние Gateway, без токена |

Для просмотра SSE в терминале используйте `curl -N` с токеном. В отдельном запросе меняйте статус по порядку `ACCEPTED → IN_TRANSIT → DELIVERED`. Состояние всех контейнеров показывает `docker compose ps`. Состояние конкретного бизнес-сервиса можно проверить внутри сети, например `docker compose exec order-service wget -qO- http://127.0.0.1:8080/actuator/health`.

## Проверки

```sh
mvn test
python3 demo.py
```

`demo.py` поднимает Compose-стенд, проверяет выдачу токена, создаёт заказ при остановленной доставке, читает ожидающее сообщение из RabbitMQ, восстанавливает сервис, повторяет то же событие и проверяет одну доставку. Затем проверяет живой SSE, общую трассу, отказ поставщика с ответом 503, автоматическое восстановление и балансировку двух реплик Delivery. Для работающего учебного стенда используйте `python3 demo.py --existing`. При изменении пароля брокера передайте `RABBIT_PASSWORD` в окружении скрипта. Вызов скрипта временно останавливает два сервиса внутри этого Compose-проекта.

## Развёртывание в Minikube

Нужны работающий Minikube, kubectl и Docker для сборки локальных образов. Манифесты формируются из `deploy/kubernetes.py`. Эта конфигурация задаёт отдельные хранилища БД и RabbitMQ, два экземпляра доставки и health probes.

```sh
docker compose build
for service in config-server discovery-server supplier-service order-service delivery-service api-gateway; do
  minikube image load "practice8/$service:local"
done
kubectl create namespace prksp8
python3 deploy/kubernetes.py | kubectl -n prksp8 apply -f -
kubectl -n prksp8 get pods
kubectl -n prksp8 port-forward svc/traefik 8188:80
```

Для просмотра RabbitMQ в отдельном терминале можно запустить `kubectl -n prksp8 port-forward svc/rabbitmq 15688:15672`. Для доступа по другому адресу генератор принимает `--public-url`. Этот адрес используется одновременно Keycloak и Gateway для проверки issuer.
