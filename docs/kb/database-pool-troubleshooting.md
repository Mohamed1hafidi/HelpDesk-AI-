# Knowledge Base — PostgreSQL & Connection Pool Troubleshooting

## Symptoms
- `HikariPool` timeout exceptions or slow database queries under load.
- Replication lag between primary and replica nodes.

## Safe Read-Only Diagnostic Steps
1. Check `helpdesk-core` `/actuator/health/readiness` (includes DB health).
2. Review recent application logs for SQL timeouts or lock contention.
3. Search similar resolved DATABASE tickets for prior configuration fixes.
4. Never restart production database pods without technician/admin approval.
