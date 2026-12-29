#!/bin/bash
set -euo pipefail
umask 077
test "$(git rev-parse HEAD)" = 3dd73060960985e18f365ba5151e6d1d858b692a
test ! -L .fluxcore
lab=.fluxcore/diag15
mkdir "$lab"
git archive HEAD pom.xml adapters 'fluxcore-*' | tar -x -C "$lab"
cd "$lab"
python3 - <<'PY'
from pathlib import Path
import re
for p in Path('.').glob('**/src/main/**/*'):
    if p.suffix not in ('.java','.yaml','.yml','.properties') or not p.is_file():
        continue
    s=p.read_text()
    new=re.sub(r'\b1808([0-9])\b',r'2908\1',s).replace(':5173',':7173').replace(':5174',':7174')
    if s!=new:
        p.write_text(new)

def patch(file, before, after):
    p,=Path('.').glob('fluxcore-*/src/main/java/**/'+file+'.java')
    s=p.read_text()
    assert s.count(before)==1
    p.write_text(s.replace(before,after))

patch("InventoryAccess","catch (TimeoutException | ExecutionException | IOException e) {",'''catch (TimeoutException | ExecutionException | IOException e) {
            System.out.printf("diag inventory trace=%s type=%s cause=%s%n", request.headers().firstValue(TraceId.HEADER).orElse("-"), e.getClass().getSimpleName(), e.getCause() == null ? "-" : e.getCause().getClass().getSimpleName());''')
patch("CatalogService","public Detail detail(long id) {\n        var row = mapper.header(id);",'''public Detail detail(long id) {
        long start = System.nanoTime();
        var row = mapper.header(id);
        long header = System.nanoTime();''')
patch("CatalogService","var skus = mapper.publicVariants(id).stream()",'''var variants = mapper.publicVariants(id);
        System.out.printf("diag product thread=%s headerUs=%d variantsUs=%d%n", Thread.currentThread().getName(), (header-start)/1000, (System.nanoTime()-header)/1000);
        var skus = variants.stream()''')
PY
mvn -o -q -Dmaven.test.skip=true package >build.log 2>&1
