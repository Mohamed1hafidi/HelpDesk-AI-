# Knowledge Base — Network & VPN Troubleshooting

## Symptoms
- Corporate VPN tunnel drops intermittently or throws connection timeout errors.
- DNS resolution fails for internal hosts (`*.helpdesk.local`).

## Safe Read-Only Diagnostic Steps
1. Verify API Gateway and Core service `/actuator/health/readiness`.
2. Inspect recent network/gateway logs for upstream connection resets.
3. Check whether MTU fragmentation or expired client VPN certificates are reported.
4. Escalate to Network team if gateway health is nominal.
