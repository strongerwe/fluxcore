import subprocess as sp, secrets, os, time, pathlib, re, sys

m = pathlib.Path(__file__).parent


def cmd(*args, **kw):
    return sp.check_output(args, text=True, **kw).strip()


def sql(q, db="fluxcore_product"):
    assert m.parent.resolve() == pathlib.Path(".fluxcore/backlog12").resolve()
    c = (m / "container").read_text()
    assert re.fullmatch("[a-f0-9]{64}", c)
    p = sp.run(
        [
            "docker",
            "exec",
            "-i",
            c,
            "sh",
            "-c",
            'export MYSQL_PWD="$MYSQL_ROOT_PASSWORD"; exec mysql -uroot --default-character-set=utf8mb4 -NBr '
            + db,
        ],
        input=q + "\n",
        capture_output=True,
        text=True,
    )
    if p.returncode:
        raise RuntimeError(
            p.stderr[:120]
            if "PASSWORD" not in q.upper() and "IDENTIFIED" not in q.upper()
            else "DB setup error"
        )
    return p.stdout.strip()


if __name__ == "__main__":
    os.umask(0o077)
    assert not (m / "container").exists()
    c = cmd(
        "docker",
        "run",
        "--rm",
        "-d",
        "--pull=never",
        "--name",
        "fluxcore-p1d12-check",
        "-p",
        "127.0.0.1::3306",
        "--tmpfs",
        "/var/lib/mysql:rw,size=1g",
        "-e",
        "MYSQL_ROOT_PASSWORD",
        "mysql:8.4",
        env={**os.environ, "MYSQL_ROOT_PASSWORD": secrets.token_hex(32)},
    )
    (m / "container").write_text(c)
    for _ in range(90):
        try:
            if sql("SELECT 1", "-h127.0.0.1") == "1":
                break
        except RuntimeError:
            pass
        time.sleep(0.6)
    else:
        raise RuntimeError("mysql readiness")
    sql(
        "UPDATE performance_schema.setup_consumers SET enabled='YES' WHERE name in ('events_statements_history_long','events_transactions_history_long','events_transactions_current')",
        "",
    )
    sql("CREATE DATABASE day3_user_test; CREATE DATABASE day3_cart_test;", "")
    for svc in (
        "user",
        "cart",
        "inventory",
        "order",
        "product",
        "payment",
        "marketing",
    ):
        db = "day3_" + svc + "_test" + ("2" if svc == "order" else "")
        if svc not in ("user", "cart"):
            sql("CREATE DATABASE " + db, "")
        for f in sorted(
            pathlib.Path("fluxcore-" + svc + "/src/main/resources/db/migration").glob(
                "V*.sql"
            )
        ):
            if svc == "marketing" and f.name.startswith("V2") and m.name[0] == "A":
                continue
            sql(f.read_text(), db)
        pw = secrets.token_hex(24)
        sql(
            f"CREATE USER '{svc}_test'@'%' IDENTIFIED BY '{pw}'; GRANT SELECT, INSERT, UPDATE, DELETE ON {db}.* TO '{svc}_test'@'%';",
            db,
        )
        addr = cmd("docker", "port", c, "3306/tcp")
        assert addr.startswith("127.0.0.1:")
        (m / (svc + ".properties")).write_text(
            f"spring.datasource.url=jdbc:mysql://{addr}/{db}?sslMode=REQUIRED&connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true\nspring.datasource.username={svc}_test\nspring.datasource.password={pw}\n"
        )
        print(svc, sql("SELECT VERSION(),@@time_zone", db))

    sql(
        f"""
  set cte_max_recursion_depth=11000;
  set @t=utc_timestamp(6);
  set @k=uuid();
  insert into campaign(id,kind,title,stage,start_at,end_at,quota,queued,issued,rule_version,creator_id,editor_id,created_at,updated_at,published_at,product_id,sku_id,sale_cent)
  values(@k,'FLASH','test','STOPPED',@t-interval 1 day,@t+interval 1 day,10000,0,10000,1,1,1,@t,@t,@t,1,1,1);
  insert into claim(id,campaign_id,customer_id,state,token,epoch,trace_id,accepted_at)
  with recursive seq(i) as (select 1 union all select i+1 from seq where i<10000)
  select uuid(),@k,i+100000,'GRANTED',uuid(),1,uuid(),timestampadd(second,-case i when 1 then 3600 when 51 then 300 when 10000 then 900 when 10001 then 7200 else 600 end,@t) from seq;
  insert into marketing_outbox(event_id,aggregate_id,event_type,envelope,status,due_at,created_at)
  select concat('00000000-0000-4000-8000-',lpad(customer_id,12,'0')),id,'GrantBenefit',
  json_object('eventId',concat('00000000-0000-4000-8000-',lpad(customer_id,12,'0')),'eventType','GrantBenefit','aggregateId',id,'payload',json_object('claimId',id,'campaignId',@k,'customerId',cast(customer_id as char))),
  'SENT',@t,accepted_at from claim where customer_id>100000;
  insert into marketing_inbox select event_id,aggregate_id,event_type,event_id,sha2(envelope,256),envelope,@t from marketing_outbox o join claim c on c.id=o.aggregate_id where c.state='GRANTED';
  insert into benefit(id,claim_id,customer_id,campaign_id,rule_version,kind,issued_at,expires_at,state)
  select uuid(),id,customer_id,@k,1,'FLASH',@t,@t+interval 2 hour,'AVAILABLE' from claim where state='GRANTED';
  """,
        db,
    )
    assert (
        sql("select count(*) from marketing_outbox where status='SENT'", db) == "10000"
    )
    indexed = sql(
        "select count(distinct index_name) from information_schema.statistics where table_schema=database() and table_name='claim' and index_name='ix_claim_audit'",
        db,
    )
    assert indexed == str(int(m.name[0] != "A"))
    print("history 10000, index", indexed)
