-- Flyway Migration V2: Initial HelpDesk Categories

INSERT INTO categories (id, code, name, description, active, created_at, updated_at)
VALUES
    ('11111111-1111-1111-1111-111111111101', 'NETWORK', 'Network & Connectivity', 'VPN, DNS, Wi-Fi, switches, and network latency issues', TRUE, NOW(), NOW()),
    ('11111111-1111-1111-1111-111111111102', 'DATABASE', 'Database Systems', 'PostgreSQL, connection pools, slow queries, and backups', TRUE, NOW(), NOW()),
    ('11111111-1111-1111-1111-111111111103', 'ACCESS', 'Access & Identity', 'Accounts, SSO, permissions, and password resets', TRUE, NOW(), NOW()),
    ('11111111-1111-1111-1111-111111111104', 'HARDWARE', 'Hardware & Devices', 'Laptops, monitors, docking stations, and peripherals', TRUE, NOW(), NOW()),
    ('11111111-1111-1111-1111-111111111105', 'SOFTWARE', 'Software & Applications', 'IDE, office suites, internal tools, and crashes', TRUE, NOW(), NOW()),
    ('11111111-1111-1111-1111-111111111106', 'SECURITY', 'Security Incidents', 'Phishing, suspicious activity, and vulnerability alerts', TRUE, NOW(), NOW()),
    ('11111111-1111-1111-1111-111111111107', 'OTHER', 'Other', 'General IT support requests', TRUE, NOW(), NOW())
ON CONFLICT (code) DO NOTHING;
