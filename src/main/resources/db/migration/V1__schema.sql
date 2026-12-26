CREATE TABLE users (
  id UUID PRIMARY KEY,
  email VARCHAR(255) NOT NULL UNIQUE,
  password_hash VARCHAR(100),
  role VARCHAR(20) NOT NULL CHECK (role IN ('CUSTOMER','RESTAURANT','RIDER','ADMIN')),
  created_at TIMESTAMPTZ NOT NULL
);
CREATE TABLE restaurants (
  id UUID PRIMARY KEY REFERENCES users(id),
  name VARCHAR(200) NOT NULL,
  lat DOUBLE PRECISION NOT NULL,
  lng DOUBLE PRECISION NOT NULL
);
CREATE TABLE menu_items (
  id UUID PRIMARY KEY,
  restaurant_id UUID NOT NULL REFERENCES restaurants(id),
  name VARCHAR(200) NOT NULL,
  price NUMERIC(12,2) NOT NULL CHECK (price > 0),
  available BOOLEAN NOT NULL
);
CREATE INDEX idx_menu_restaurant ON menu_items(restaurant_id);
CREATE TABLE riders (
  id UUID PRIMARY KEY REFERENCES users(id),
  capacity INTEGER NOT NULL CHECK (capacity > 0),
  active_load INTEGER NOT NULL DEFAULT 0,
  last_seen_at TIMESTAMPTZ,
  CONSTRAINT chk_rider_load CHECK (active_load >= 0 AND active_load <= capacity)
);
CREATE TABLE orders (
  id UUID PRIMARY KEY,
  customer_id UUID NOT NULL REFERENCES users(id),
  restaurant_id UUID NOT NULL REFERENCES restaurants(id),
  status VARCHAR(20) NOT NULL CHECK (status IN ('PLACED','ACCEPTED','READY','PICKED_UP','DELIVERED','CANCELLED')),
  total NUMERIC(12,2) NOT NULL CHECK (total > 0),
  payment_status VARCHAR(20) NOT NULL CHECK (payment_status IN ('PENDING','SUCCEEDED')),
  assigned_rider_id UUID REFERENCES riders(id),
  delivery_lat DOUBLE PRECISION NOT NULL,
  delivery_lng DOUBLE PRECISION NOT NULL,
  next_dispatch_at TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL,
  updated_at TIMESTAMPTZ NOT NULL,
  version BIGINT NOT NULL
);
CREATE INDEX idx_orders_customer ON orders(customer_id, status);
CREATE INDEX idx_orders_restaurant ON orders(restaurant_id, status);
CREATE INDEX idx_orders_rider ON orders(assigned_rider_id, status);
CREATE INDEX idx_orders_dispatch ON orders(next_dispatch_at) WHERE status = 'READY' AND assigned_rider_id IS NULL;
CREATE TABLE order_items (
  id UUID PRIMARY KEY,
  order_id UUID NOT NULL REFERENCES orders(id),
  name VARCHAR(200) NOT NULL,
  quantity INTEGER NOT NULL CHECK (quantity > 0),
  unit_price NUMERIC(12,2) NOT NULL CHECK (unit_price > 0)
);
CREATE INDEX idx_items_order ON order_items(order_id);
CREATE TABLE payments (
  id UUID PRIMARY KEY,
  order_id UUID NOT NULL UNIQUE REFERENCES orders(id),
  provider_payment_id VARCHAR(255) NOT NULL UNIQUE,
  amount NUMERIC(12,2) NOT NULL,
  status VARCHAR(20) NOT NULL,
  created_at TIMESTAMPTZ NOT NULL
);
CREATE TABLE webhook_events (
  event_id VARCHAR(255) PRIMARY KEY,
  type VARCHAR(100) NOT NULL,
  payload_hash VARCHAR(64) NOT NULL,
  processed_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE rider_offers (
  id UUID PRIMARY KEY,
  order_id UUID NOT NULL REFERENCES orders(id),
  rider_id UUID NOT NULL REFERENCES riders(id),
  status VARCHAR(20) NOT NULL CHECK (status IN ('PENDING','ACCEPTED','REJECTED','EXPIRED')),
  expires_at TIMESTAMPTZ NOT NULL,
  created_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_offers_rider ON rider_offers(rider_id, status, expires_at);
CREATE INDEX idx_offers_order ON rider_offers(order_id, status);
CREATE INDEX idx_offers_expiry ON rider_offers(status, expires_at);
CREATE TABLE rider_assignments (
  id UUID PRIMARY KEY,
  order_id UUID NOT NULL UNIQUE REFERENCES orders(id),
  rider_id UUID NOT NULL REFERENCES riders(id),
  status VARCHAR(20) NOT NULL CHECK (status IN ('ACTIVE','COMPLETED','CANCELLED')),
  assigned_at TIMESTAMPTZ NOT NULL,
  completed_at TIMESTAMPTZ
);
CREATE TABLE order_events (
  id UUID PRIMARY KEY,
  order_id UUID NOT NULL REFERENCES orders(id),
  actor_id UUID,
  from_status VARCHAR(20),
  to_status VARCHAR(20) NOT NULL,
  created_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_events_order ON order_events(order_id, created_at);
CREATE TABLE idempotency_records (
  customer_id UUID NOT NULL REFERENCES users(id),
  idempotency_key VARCHAR(200) NOT NULL,
  order_id UUID NOT NULL,
  PRIMARY KEY (customer_id, idempotency_key)
);
CREATE TABLE outbox_events (
  id UUID PRIMARY KEY,
  order_id UUID NOT NULL REFERENCES orders(id),
  created_at TIMESTAMPTZ NOT NULL,
  published_at TIMESTAMPTZ
);
CREATE INDEX idx_outbox_pending ON outbox_events(created_at) WHERE published_at IS NULL;
