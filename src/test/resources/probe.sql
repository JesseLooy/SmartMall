-- Sample compatibility schema. Live databases must expose these names as tables or views.
CREATE TABLE IF NOT EXISTS ai_business_trace (
 trace_id VARCHAR(128) PRIMARY KEY, order_id VARCHAR(80), product_id BIGINT, user_id VARCHAR(100), service_name VARCHAR(100)
);
CREATE TABLE IF NOT EXISTS ai_business_event (
 event_id VARCHAR(100) PRIMARY KEY, trace_id VARCHAR(128) NOT NULL, metric VARCHAR(100) NOT NULL,
 actual_value VARCHAR(2048) NOT NULL, expected_value VARCHAR(200), service_name VARCHAR(100) NOT NULL,
 observed_at TIMESTAMP NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_probe_trace_metric ON ai_business_event(trace_id,metric,observed_at);
CREATE TABLE IF NOT EXISTS ai_product_view (
 product_id INT PRIMARY KEY, name VARCHAR(200), category VARCHAR(80), price DECIMAL(12,2), description VARCHAR(1000)
);
CREATE TABLE IF NOT EXISTS ai_order_view (
 order_id VARCHAR(80) PRIMARY KEY, user_id VARCHAR(100), status VARCHAR(40), payment_status VARCHAR(40)
);
