from pathlib import Path
import secrets
root=Path(__file__).resolve().parents[1]
env=root/'.env'
if env.exists():
    raise SystemExit('Existing .env preserved. Delete it manually only if you intend to regenerate credentials.')
value=(root/'.env.example').read_text()
for key in ['POSTGRES_PASSWORD','RABBIT_PASSWORD','REDIS_PASSWORD','JWT_SECRET','DEMO_PASSWORD','GRAFANA_PASSWORD']:
    value=value.replace(key+'=\n',key+'='+secrets.token_hex(24)+'\n')
env.touch(mode=0o600,exist_ok=False)
env.write_text(value)
print('Created .env. Demo login: admin@taskgrid.local or user@taskgrid.local. Password is DEMO_PASSWORD in .env.')
