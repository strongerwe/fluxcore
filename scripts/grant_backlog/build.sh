#!/bin/bash
set -euo pipefail
umask 077
lab=.fluxcore/backlog12
test ! -L .fluxcore
mkdir -p .fluxcore
mkdir "$lab"
git archive HEAD pom.xml adapters 'fluxcore-*' | tar -x -C "$lab"
cd "$lab"
python3 - <<'PY'
from pathlib import Path
import re
for p in Path('.').rglob('*'):
    if not p.is_file() or '/src/main/' not in str(p) or p.suffix not in ('.java','.yaml','.yml','.properties'):
        continue
    s=p.read_text()
    new=re.sub(r'\b1808([0-9])\b',r'2908\1',s).replace(':5173',':7173').replace(':5174',':7174')
    if s!=new:
        p.write_text(new)
PY
mvn -o -q -DskipTests -Dmaven.test.skip=true package > build.log 2>&1
