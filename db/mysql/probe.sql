-- Sample compatibility schema. Live databases must expose these names as tables or views.
CREATE TABLE IF NOT EXISTS ai_business_trace (
 trace_id VARCHAR(128) PRIMARY KEY, order_id VARCHAR(80), product_id BIGINT, user_id VARCHAR(100), service_name VARCHAR(100)
);
CREATE TABLE IF NOT EXISTS ai_business_event (
 event_id VARCHAR(100) PRIMARY KEY, trace_id VARCHAR(128) NOT NULL, metric VARCHAR(100) NOT NULL,
 actual_value VARCHAR(2048) NOT NULL, expected_value VARCHAR(200), service_name VARCHAR(100) NOT NULL,
 observed_at TIMESTAMP NOT NULL
);
CREATE INDEX idx_probe_trace_metric ON ai_business_event(trace_id,metric,observed_at);
CREATE OR REPLACE VIEW ai_product_view AS
SELECT p.product_id, p.product_name AS name, t.type_name AS category, p.price, p.description
FROM product p JOIN product_type t ON p.type_id = t.type_id
WHERE p.status = 1;

CREATE OR REPLACE VIEW ai_order_view AS
SELECT CAST(order_id AS CHAR) AS order_id, CAST(user_id AS CHAR) AS user_id, status,
       CASE WHEN status = 'PAID' THEN 'PAID' WHEN status IN ('PENDING','CANCELED') THEN 'UNPAID' ELSE 'UNKNOWN' END AS payment_status
FROM order_info;
