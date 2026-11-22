CREATE OR REPLACE SQL SECURITY INVOKER VIEW v_settlement_period AS
SELECT s.id, s.operator_id, s.station_id, s.period_start, s.status, s.version_no, v.payable_amount
FROM settlement s LEFT JOIN settlement_version v
ON v.settlement_id=s.id AND v.version_no=s.version_no;

CREATE OR REPLACE SQL SECURITY INVOKER VIEW v_settlement_difference AS
SELECT s.id settlement_id,s.operator_id,s.station_id,l.order_id,d.id difference_id,
       d.difference_type,d.amount_delta,d.status,d.resolution
FROM reconciliation_difference d JOIN settlement_line l ON l.id=d.line_id
JOIN settlement s ON s.id=l.settlement_id;

CREATE OR REPLACE SQL SECURITY INVOKER VIEW v_settlement_invoice_register AS
SELECT s.id settlement_id,s.operator_id,s.station_id,i.invoice_no,i.kind,i.original_id,i.amount,i.issued_at
FROM settlement_invoice i JOIN settlement s ON s.id=i.settlement_id;
