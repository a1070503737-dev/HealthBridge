"""Check the actual 1->2 SQL against the Room schemas, preserving a v1 mapping."""
import json
from pathlib import Path
import re
import sqlite3

app = Path(__file__).resolve().parents[1] / 'app'
schemas = app / 'schemas/com.personal.healthbridge.BridgeDatabase'
source = (app / 'src/main/java/com/personal/healthbridge/Ledger.kt').read_text(encoding='utf8')

def schema(n):
    conn = sqlite3.connect(':memory:')
    data = json.loads((schemas / f'{n}.json').read_text(encoding='utf8'))['database']
    for table in data['entities']:
        conn.execute(table['createSql'].replace('${TABLE_NAME}', table['tableName']))
    return conn

old = schema(1)
new = schema(2)
old.execute("INSERT INTO Mapping VALUES ('existing', '2026-12-16', 'Asia/Shanghai', 1, 2, 3, 4, 5)")
old.execute("INSERT INTO Event (at, action, code) VALUES (1,'test','OK')")
statements = re.findall(r'db\.execSQL\(("""|")(.*?)\1\)', source, re.S)
assert len(statements) == 2
for _, sql in statements:
    old.execute(sql)
for table in ['Event', 'Mapping', 'SyncStatus']:
    query = f'PRAGMA table_info({table})'
    assert old.execute(query).fetchall() == new.execute(query).fetchall(), table
assert old.execute('SELECT clientId,version FROM Mapping').fetchone() == ('existing',4)
assert old.execute('SELECT diagnostic FROM Event').fetchone() == ('',)
assert old.execute('PRAGMA integrity_check').fetchone() == ('ok',)
print('v1->v2 SQLite schema, mapping and event retention OK')
