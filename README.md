
# 🍅 Tomato Live
### Real-Time Food Delivery Dispatch & Tracking Platform

Tomato Live is a scalable, event-driven food delivery platform designed to handle a target workload of 50,000 orders per day in a single city. It automates order processing, intelligent rider allocation, payment verification, and real-time delivery tracking using modern backend technologies.

**Java 21 | Spring Boot 3.3 | PostgreSQL | Redis | Apache Kafka | React.js | Docker**

## 🚀 Live Links

- **Live Backend:** https://tomato-xl91.onrender.com
- **Swagger API Docs:** https://tomato-xl91.onrender.com/docs
- **GitHub:** https://github.com/pooja030406/tomato

## ✨ Key Features

### 1. Intelligent Rider Dispatch
- Redis GEO-based nearest rider discovery.
- Automatic allocation of available riders based on geographical proximity.
- Kafka-powered asynchronous order dispatch.
- PostgreSQL transaction locking for concurrency-safe rider allocation.
- Rider capacity management and reservation.
- Automatic offer expiration and rider capacity release.
- Periodic order re-dispatch when eligible riders are unavailable.

### 2. Real-Time Order Tracking
- Rider location updates every 5 seconds.
- Redis TTL-based rider availability tracking.
- Server-Sent Events (SSE) for real-time order tracking.
- Live order status updates.
- Geographical distance-based delivery ETA estimation.

### 3. Secure Payment Processing
- Mock payment checkout with configurable success and failure outcomes.
- HMAC-SHA256 signed payment webhook verification.
- Webhook timestamp validation.
- Idempotent payment event processing.
- Payment-state validation before restaurant order acceptance.
- Payment attempt management and transaction references.

### 4. Reliability & Concurrency
- Idempotency-Key support for order creation.
- Transactional Outbox Pattern for reliable event publishing.
- Kafka-based asynchronous event processing.
- PostgreSQL row-level locking using `FOR UPDATE SKIP LOCKED`.
- Unique database constraints to prevent duplicate rider assignments.
- Database-level rider capacity validation.
- Safe order and rider state transitions.

### 5. Authentication & Role-Based Access
JWT-based authentication with four user roles:

| Role | Features |
|---|---|
| Customer | Browse restaurants, place orders, payments and track deliveries |
| Restaurant | Manage menus, view incoming orders and update order status |
| Rider | Update location, view delivery offers and accept/reject orders |
| Admin | Administrative access and platform management |

### 6. AI-Powered Customer Support
- AI-assisted customer support endpoint.
- OpenRouter API integration.
- Configurable AI model and API endpoint.
- Deterministic fallback responses when AI configuration is unavailable.

---

## 🏗️ System Architecture

```mermaid
flowchart TD
    A[React Frontend] --> B[Spring Boot REST API]
    B --> C[JWT Security]
    B --> D[Order Service]
    D --> E[(PostgreSQL)]
    D --> F[Transactional Outbox]
    F --> G[Apache Kafka]
    G --> H[Dispatch Consumer]
    H --> I[Redis GEO]
    H --> E
    H --> J[Rider Offer]
    J --> K[Rider Client]
    K --> B
    B --> L[SSE Live Tracking]
    B --> M[Payment Webhook]
    M --> E
    B --> N[AI Support - OpenRouter]
```

### Order Dispatch Workflow

1. Customer places an order using an idempotency key.
2. Customer initiates the payment process.
3. Payment webhook is verified using HMAC-SHA256.
4. Restaurant accepts the paid order and marks it READY.
5. Transactional outbox generates a dispatch event.
6. Kafka asynchronously delivers the event to the dispatch consumer.
7. Redis GEO identifies nearby riders.
8. PostgreSQL locking and capacity checks reserve an eligible rider.
9. A delivery offer is created.
10. Rider accepts the offer and gets assigned to the order.
11. Customer receives real-time tracking updates through SSE.

---

## 🛠️ Technology Stack

| Technology | Usage |
|---|---|
| Java 21 | Backend development |
| Spring Boot 3.3.5 | Application framework |
| Spring Security | Authentication and authorization |
| JWT | Secure token-based authentication |
| Spring Data JPA | Database operations |
| PostgreSQL | Relational database |
| Redis GEO | Location-based rider discovery |
| Redis TTL | Rider availability management |
| Apache Kafka | Asynchronous event processing |
| Server-Sent Events | Real-time communication |
| React.js | Frontend development |
| Docker & Docker Compose | Containerization |
| Maven | Build and dependency management |
| Swagger / OpenAPI | API documentation |
| OpenRouter | AI-powered customer support |

---

## 📂 Project Structure

```text
tomato-live/
├── src/
│   ├── main/
│   │   └── java/
│   │       └── ...
│   │           ├── controller/
│   │           ├── service/
│   │           ├── repository/
│   │           ├── entity/
│   │           ├── dto/
│   │           ├── security/
│   │           ├── config/
│   │           ├── exception/
│   │           └── dispatch/
│   │               ├── queue/
│   │               └── schedulers/
│   └── test/
├── frontend/
├── scripts/
├── Dockerfile
├── docker-compose.yml
├── pom.xml
├── .env.example
└── README.md
```

---

## 🔌 API Endpoints

| Method | Endpoint | Description |
|---|---|---|
| POST | `/api/auth/register` | User registration |
| POST | `/api/auth/login` | User authentication |
| GET | `/api/restaurants` | Browse restaurants |
| GET | `/api/restaurants/{id}` | Restaurant details |
| GET | `/api/restaurants/{id}/menu` | View restaurant menu |
| POST | `/api/orders` | Create an order |
| GET | `/api/orders/my-orders` | Customer order history |
| GET | `/api/orders/{id}` | Get order details |
| GET | `/api/orders/{id}/track` | Real-time order tracking |
| POST | `/api/orders/{id}/payments` | Initiate payment |
| GET | `/api/orders/{id}/payments` | View payment details |
| POST | `/api/payments/webhook` | Payment webhook verification |
| POST | `/api/riders/{id}/location` | Update rider location |
| GET | `/api/riders/{id}/offers` | Retrieve delivery offers |
| POST | `/api/riders/{id}/offers/{offerId}/accept` | Accept delivery offer |
| POST | `/api/riders/{id}/offers/{offerId}/reject` | Reject delivery offer |
| POST | `/api/support/ask` | AI customer support |

---

## ⚙️ Getting Started

### Prerequisites
- JDK 21
- Maven 3.9+
- Docker and Docker Compose
- Node.js and npm

### 1. Clone Repository

```bash
git clone https://github.com/pooja030406/tomato.git
cd tomato
```

### 2. Configure Environment

```bash
cp .env.example .env
```

Configure the required JWT secret, database, Redis, Kafka and payment webhook settings.

### 3. Start Application

```bash
docker compose up --build
```

### 4. Verify Application

```bash
curl http://localhost:8080/actuator/health
```

### 5. Access Swagger Documentation

```text
http://localhost:8080/docs
```

---

## ⚡ Core Engineering Concepts

- Event-Driven Architecture
- Asynchronous Processing with Apache Kafka
- Transactional Outbox Pattern
- Geospatial Indexing with Redis GEO
- Distributed System Design
- Database Transactions and Row-Level Locking
- Race Condition Prevention
- Idempotent API Design
- HMAC-Based Webhook Security
- JWT Authentication and RBAC
- Real-Time Communication with SSE
- Automated Dispatch and Resource Management

---

<p align="center">

### 🍅 Tomato Live
**From Order Placement to Intelligent Rider Dispatch and Live Delivery Tracking.**

Built with Java, Spring Boot, Kafka, Redis and PostgreSQL.

</p>
