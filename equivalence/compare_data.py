"""Compare the data each page of the upgraded .NET app shows with what the Spring API returns.

Both apps answer from the same rows: a NEW database is copied from the legacy one (read only), the .NET app
runs on it, and its rows are exported into the Spring app. Rules: equivalence/EXTRACTION-RULE.md.

  py -3 equivalence/compare_data.py --catalog <new database name> --out <new folder>

Exit code: 0 no differences, 1 differences, 2 the run itself failed. It never approves a difference.
"""
import argparse, datetime as dt, html.parser, http.cookiejar, json, os, re, subprocess, sys, time
import urllib.error, urllib.parse, urllib.request
from concurrent.futures import ThreadPoolExecutor
from decimal import Decimal, ROUND_HALF_UP
from pathlib import Path

HERE = Path(__file__).resolve().parent
DEV = HERE.parent.parent
NET = DEV / "master-antique-repair-upgrade/modernized/antique-repair/app"
SERVER = r"(localdb)\MSSQLLocalDB"
LEGACY = "aspnet-MasterAntiqueRepair-e93a6129-7f74-4486-97e8-8d4ab1a709b4"
JDK = os.environ.get("REPAIR_JDK", "C:/Users/Bilbo/tools/jdk-21.0.13.1+2")  # not on PATH on this machine
MISSING = "<not in API>"
# The published regression-seed test accounts (legacy README).
CUSTOMERS = {f"customer{i}": f"CustomerPass{i}{i}{i}!" for i in range(1, 9)}
EMPLOYEES = {f"employee{i}": f"EmployeePass{i}{i}{i}!" for i in range(1, 4)}
MANAGER = ("manager", "ManagerPass123!")
SEARCHES = ["desk", "DESK", "%", "_", "'", "chair", "Victorian mahogany", "zzzz-not-there", "  oak  ", "é", "e", "", "[a]"]
ODD_IDS = ["0", "-1", "99999", "2147483647"]
FILTERS = [None, "1", "5", "24", "99999"]


# ---------- infrastructure ----------
def sql(query, db="master"):
    r = subprocess.run(["sqlcmd", "-l", "60", "-S", SERVER, "-d", db, "-I", "-b", "-y", "0", "-f", "65001", "-Q", "set nocount on; " + query],
                       capture_output=True)
    out = r.stdout.decode("utf-8", "replace")
    if r.returncode: raise RuntimeError(out + r.stderr.decode("utf-8", "replace"))
    return out.strip()


def dotnet_env(**extra):
    root = Path(os.environ["LOCALAPPDATA"]) / "Microsoft/dotnet"
    return str(root / "dotnet.exe"), {**os.environ, "DOTNET_ROOT": str(root), **extra}


def conn(db):
    return f"Server={SERVER};Database={db};Trusted_Connection=True;MultipleActiveResultSets=true;TrustServerCertificate=True"


def prepare(catalog):
    if sql(f"select case when db_id('{catalog}') is null then 0 else 1 end") == "0":
        exe, env = dotnet_env()
        subprocess.run([exe, "run", "--project", str(NET / "tools/MasterAntiqueRepair.DataCopy"), "--",
                        "--source", conn(LEGACY), "--target", conn(catalog)], env=env, check=True, stdout=subprocess.DEVNULL)
    # Metrics cover the last 7 days only. Move every date in the COPY forward by the same whole number of
    # days, so the newest row is from today and the window is not empty.
    days = int(sql("select datediff(day, max(Timestamp), getdate()) from AuditLogs", catalog))
    if days > 0:
        a = lambda c: f"{c}=dateadd(day,{days},{c})"
        sql(f"set xact_abort on; begin tran; update Users set {a('CreatedAt')},{a('DeletedAt')}; update Comments set {a('CreatedAt')}; update AuditLogs set {a('Timestamp')};"
            f"update Tickets set {a('SubmittedDate')},{a('AssignedDate')},{a('CompletedDate')}; commit", catalog)
    return days


def export(catalog, path):
    d = lambda c: f"convert(varchar(23),{c},121) {c}"
    q = {"Users": f"Id,Name,Discriminator,{d('CreatedAt')},{d('DeletedAt')}",
         "Tickets": f"Id,User_Id,Customer_Id,State,Description,{d('SubmittedDate')},{d('AssignedDate')},{d('CompletedDate')}",
         "Comments": f"Id,UserId,TicketId,Text,{d('CreatedAt')}",
         "AuditLogs": f"Id,{d('Timestamp')},UserId,Action,EntityType,EntityId"}
    rows = {}
    for table, cols in q.items():
        out = sql(f"declare @j nvarchar(max)=(select {cols} from {table} order by Id for json path, include_null_values); select @j", catalog)
        rows[table] = json.loads(out[out.index("["):].replace("\r", "").replace("\n", ""))
    path.write_text(json.dumps(rows, ensure_ascii=False), encoding="utf-8")
    return rows


def stop(p):  # only processes this script started, with their children
    if p and p.poll() is None: subprocess.run(["taskkill", "/T", "/F", "/PID", str(p.pid)], capture_output=True)


def wait(check, seconds, what, proc, log):
    end = time.time() + seconds
    while time.time() < end:
        if proc.poll() is not None: raise RuntimeError(f"{what} stopped (exit {proc.returncode}); see {log}")
        try:
            if check(): return
        except Exception: pass
        time.sleep(0.5)
    raise RuntimeError("timed out waiting for " + what)


# ---------- a small DOM (standard library only) ----------
VOID = {"area", "base", "br", "col", "hr", "img", "input", "link", "meta"}


class Node:
    def __init__(self, tag, attrs, parent): self.tag, self.attrs, self.parent, self.kids = tag, dict(attrs), parent, []
    def all(self, tag=None, **at):
        for k in self.kids:
            if isinstance(k, Node):
                if (tag is None or k.tag == tag) and all(k.attrs.get(a) == v for a, v in at.items()): yield k
                yield from k.all(tag, **at)
    def one(self, tag=None, **at): return next(self.all(tag, **at), None)
    def raw(self): return "".join(k if isinstance(k, str) else k.raw() for k in self.kids)
    # .NET's "g" format puts U+202F before AM/PM; whitespace runs are layout in HTML.
    def text(self): return norm(self.raw())
    def cells(self): return [k for k in self.kids if isinstance(k, Node) and k.tag == "td"]


def norm(s): return re.sub(r"\s+", " ", s or "").strip()


class Dom(html.parser.HTMLParser):
    def __init__(self, src):
        super().__init__(convert_charrefs=True)
        self.root = self.cur = Node("root", [], None)
        self.feed(src); self.close()
    def handle_starttag(self, tag, attrs):
        n = Node(tag, attrs, self.cur); self.cur.kids.append(n)
        if tag not in VOID: self.cur = n
    def handle_startendtag(self, tag, attrs): self.cur.kids.append(Node(tag, attrs, self.cur))
    def handle_endtag(self, tag):
        n = self.cur
        while n.parent and n.tag != tag: n = n.parent
        if n.parent: self.cur = n.parent
    def handle_data(self, d): self.cur.kids.append(d)


# ---------- the .NET side: what each page shows ----------
class NetSession:
    def __init__(self, base):
        self.base = base
        self.o = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
    def get(self, path, data=None):
        with self.o.open(self.base + path, data, timeout=60) as r: return r.geturl(), Dom(r.read().decode("utf-8")).root
    def login(self, user, password):
        token = self.get("/Account/Login")[1].one("input", name="__RequestVerificationToken").attrs["value"]
        url, _ = self.get("/Account/Login", urllib.parse.urlencode(
            {"UserName": user, "Password": password, "__RequestVerificationToken": token}).encode())
        if "/Account/Login" in url: raise RuntimeError("could not log in as " + user)
        return self


def net_comments(node):
    return [[norm(li.one("span").attrs["data-content"]), li.one("small").text().strip("()")] for li in node.all("li")] if node else []


def with_all(row): return {**row, "allComments": sorted(row["employeeComments"] + row["customerComments"])}


def net_rows(table): return [r for r in table.all("tr") if "data-ticket-id" in r.attrs] if table else []


def net_customer(p):
    return [with_all({"id": c[0].text(), "description": c[1].text(), "state": c[2].text(), "submitted": c[3].text(),
                      "employeeComments": net_comments(c[4]), "customerComments": net_comments(c[5])})
            for c in (r.cells() for r in net_rows(p.one(id="MyTicketsGrid")))]


def net_employee(p):
    return {"unassigned": [{"id": c[0].text(), "description": c[1].text(), "submitted": c[2].text()}
                           for c in (r.cells() for r in net_rows(p.one(id="UnassignedGrid")))],
            "mine": [with_all({"id": c[0].text(), "description": c[1].text(), "state": c[2].text(), "assigned": c[3].text(),
                               "completed": c[4].text(), "employeeComments": net_comments(c[5]), "customerComments": net_comments(c[6])})
                     for c in (r.cells() for r in net_rows(p.one(id="MyTicketsGrid")))]}


def net_ticket(p):
    if p.one(id="NotFoundPanel"): return "not found"
    t = p.one(id="TicketPanel")
    dd = {k.text(): v for k, v in zip(t.all("dt"), t.all("dd"))}
    def person(n):
        a = n.one("a")
        return [a.attrs["href"].split("=")[-1], a.text()] if a else None
    kids, lists, cur = t.kids, {}, None
    for k in (k for k in kids if isinstance(k, Node)):
        if k.tag == "h4": cur = k.text().split(" Comments")[0]
        elif k.tag == "ul" and cur: lists[cur] = k
    return with_all({"id": t.one("h3").text().split("#")[1], "description": dd["Description"].text(), "state": dd["Status"].text(),
                     "customer": person(dd["Customer"]), "assignee": person(dd["Assigned To"]), "submitted": dd["Submitted"].text(),
                     "assigned": dd["Assigned"].text(), "completed": dd["Completed"].text(),
                     "employeeComments": net_comments(lists.get("Employee")), "customerComments": net_comments(lists.get("Customer"))})


def net_person(p, kind):
    if p.one(id=kind + "NotFoundPanel"): return "not found"
    n = p.one(id=kind + "Panel")
    dd = [d.text() for d in n.all("dd")]
    return {"id": re.search(r"#(\d+)", n.one("h4").text()).group(1), "deleted": n.one("h4").one("span") is not None,
            "name": dd[0], "created": dd[1],
            "tickets": [[c.text().lstrip("#") if i == 0 else c.text() for i, c in enumerate(r.cells())] for r in n.one("tbody").all("tr")]}


def net_lists(p):
    opts = lambda i: [o for o in p.one("select", id=i).all("option") if o.attrs.get("value")]
    def people(i):
        out = []
        for o in opts(i):
            t = o.text().split(" - ", 1)[1]
            out.append([o.attrs["value"], t.removesuffix(" (deleted)"), t.endswith(" (deleted)")])
        return out
    return {"tickets": [o.attrs["value"] for o in opts("TicketIdDropDown")],
            "customers": people("CustomerIdDropDown"), "employees": people("EmployeeIdDropDown")}


def net_search(p):
    e = p.one(id="CommentSearchErrorPanel")
    if e: return {"error": e.text()}
    return [{"type": c[0].text(), "text": norm(c[1].one("span").attrs["data-content"]), "author": c[2].text(),
             "posted": c[3].text(), "ticket": c[4].text().lstrip("#")}
            for c in (r.cells() for r in p.one(id="CommentSearchResults").one("tbody").all("tr"))]


def net_audit(p):
    rows = []
    for r in (k for k in p.one(id="AuditLogGrid").kids if isinstance(k, Node) and k.tag == "tr"):
        c = r.cells()
        if len(c) != 6: continue
        a = c[5].one("a")
        rows.append([x.text() for x in c[:5]] + [a.attrs["href"].split("=")[-1] if a else None])
    return rows


def net_metrics(p):
    if p.one(id="NoDataPanel"): return "no data"
    chart = next(re.search(r"var metricsChartData = (\{.*?\});", s.raw(), re.S) for s in p.all("script") if "var metricsChartData" in s.raw())
    lit = {i: p.one(id=i + "Literal").text() for i in ("PeriodTotal", "AveragePerDay", "AverageCreatedPerDay", "ClosedCreatedRatio",
           "MostProductiveDay", "BusiestEmployee", "QuietDays", "TotalComments", "AverageCommentsPerDay", "EmployeeComments",
           "CustomerComments", "MostCommentedTicket")}
    return {**lit, "chart": json.loads(chart.group(1))}


# ---------- the Spring side: the same shape from the JSON ----------
class Api:
    def __init__(self, base, user_id, role): self.base, self.h = base, {"X-Test-User-Id": str(user_id), "X-Test-Role": role}
    def get(self, path):
        try:
            with urllib.request.urlopen(urllib.request.Request(self.base + path, headers=self.h), timeout=60) as r: return r.status, json.load(r)
        except urllib.error.HTTPError as e:
            b = e.read()
            return e.code, json.loads(b) if b[:1] == b"{" else None


def g(iso):
    if not iso: return ""
    t = dt.datetime.fromisoformat(iso[:19])
    return f"{t.month}/{t.day}/{t.year} {t.hour % 12 or 12}:{t.minute:02d} {'AM' if t.hour < 12 else 'PM'}"


def fmt(x, places): return str(Decimal(x).quantize(Decimal(1).scaleb(-places), ROUND_HALF_UP))
def md(iso): d = dt.date.fromisoformat(iso); return f"{d:%b} {d.day}"


def api_comments(t):
    cs = t["comments"] or []
    row = lambda c: [norm(c["text"]), g(c["createdAt"])]
    # The page shows employee and customer comments apart, so the API must say which is which.
    known = all("role" in c["author"] for c in cs)
    pick = lambda role: [row(c) for c in cs if c["author"]["role"] == role] if known else MISSING
    return {"employeeComments": pick("EMPLOYEE"), "customerComments": pick("CUSTOMER"), "allComments": sorted(map(row, cs))}


def base(t): return {"id": str(t["id"]), "description": norm(t["description"])}


def api_customer(ts): return [{**base(t), "state": t["state"], "submitted": g(t["submittedDate"]), **api_comments(t)} for t in ts]


def api_employee(un, mine):
    return {"unassigned": [{**base(t), "submitted": g(t["submittedDate"])} for t in un],
            "mine": [{**base(t), "state": t["state"], "assigned": g(t["assignedDate"]), "completed": g(t["completedDate"]), **api_comments(t)} for t in mine]}


def api_ticket(s, t):
    if s == 404: return "not found"
    if s != 200: return {"status": s}
    p = lambda u: [str(u["id"]), u["userName"]] if u else None
    return {**base(t), "state": t["state"], "customer": p(t["customer"]), "assignee": p(t["assignee"]), "submitted": g(t["submittedDate"]),
            "assigned": g(t["assignedDate"]), "completed": g(t["completedDate"]), **api_comments(t)}


def api_person(s, u, ts):
    if s == 404: return "not found"
    return {"id": str(u["id"]), "deleted": u["deleted"], "name": u["userName"], "created": g(u["createdAt"]) if "createdAt" in u else MISSING,
            "tickets": [[str(t["id"]), norm(t["description"]), t["state"]] for t in ts]}


def api_search(s, b):
    if s != 200: return {"error": (b or {}).get("message", f"status {s}")}
    return [{"type": r["type"], "text": norm(r["text"]), "author": r["authorName"], "posted": g(r["posted"]), "ticket": str(r["ticketId"])} for r in b]


def api_audit(b):
    return [[g(r["timestamp"]), r["user"]["userName"], r["action"], r["entityType"], str(r["entityId"]),
             None if r["ticketId"] is None else str(r["ticketId"])] for r in b["items"]]


def api_metrics(m):
    if not m["hasData"]: return "no data"
    n = lambda l: [{"label": c["label"], "count": c["count"]} for c in l]
    ratio = fmt(m["closedCreatedRatio"], 2) if m["closedCreatedRatio"] is not None else "N/A"
    return {"PeriodTotal": str(m["periodTotal"]), "AveragePerDay": fmt(m["averagePerDay"], 1), "AverageCreatedPerDay": fmt(m["averageCreatedPerDay"], 1),
            "ClosedCreatedRatio": f"{m['periodTotal']} / {m['createdInPeriod']} = {ratio}",
            "MostProductiveDay": f"{md(m['mostProductiveDay'])} ({m['mostProductiveDayCount']} closed)",
            "BusiestEmployee": f"{m['busiestEmployeeLabel']} ({m['busiestEmployeeTotal']} closed)" if m["busiestEmployeeLabel"] is not None else "(none)",
            "QuietDays": f"{m['quietDays']} of {len(m['days'])}", "TotalComments": str(m["totalComments"]),
            "AverageCommentsPerDay": fmt(m["averageCommentsPerDay"], 1), "EmployeeComments": str(m["employeeCommentCount"]),
            "CustomerComments": str(m["customerCommentCount"]),
            "MostCommentedTicket": f"#{m['mostCommentedTicketId']} ({m['mostCommentedTicketCount']} comments)" if m["mostCommentedTicketId"] is not None else "(none)",
            "chart": {"dayLabels": [md(d) for d in m["days"]], "employeeSeries": m["employeeSeries"], "periodTotal": m["periodTotal"],
                      "customerCommentCounts": n(m["customerCommentCounts"]), "employeeCommentCounts": n(m["employeeCommentCounts"])}}


# ---------- comparison ----------
def diff(a, b, path=""):
    if type(a) is type(b) and isinstance(a, dict):
        for k in sorted(a.keys() | b.keys()): yield from diff(a.get(k, "<absent>"), b.get(k, "<absent>"), f"{path}.{k}")
    elif type(a) is type(b) and isinstance(a, list) and len(a) == len(b):
        for i, (x, y) in enumerate(zip(a, b)): yield from diff(x, y, f"{path}[{i}]")
    elif a != b: yield {"field": path.lstrip("."), "net": a, "spring": b}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--catalog", required=True); ap.add_argument("--out", required=True, type=Path)
    ap.add_argument("--api", type=Path, default=HERE.parent / "api", help="Spring project to test (a scratch copy for a planted fault)")
    ap.add_argument("--net-port", default="5270"); ap.add_argument("--api-port", default="8082")
    o = ap.parse_args()
    if not re.fullmatch(r"\w+", o.catalog): ap.error("catalog: letters, digits and _ only")
    if o.out.exists() and any(o.out.iterdir()): ap.error(f"{o.out} is not empty; earlier evidence is never overwritten")
    o.out.mkdir(parents=True, exist_ok=True)
    out = o.out.resolve()
    net = api = None
    started = time.time()
    try:
        shifted = prepare(o.catalog)
        exe, env = dotnet_env(ASPNETCORE_URLS=f"http://localhost:{o.net_port}", ConnectionStrings__DefaultConnection=conn(o.catalog))
        web = NET / "src/MasterAntiqueRepair.Web"
        net = subprocess.Popen([exe, str(web / "bin/Debug/net10.0/MasterAntiqueRepair.Web.dll")], cwd=web, env=env,
                               stdout=open(out / "net.log", "wb"), stderr=subprocess.STDOUT)
        nb, ab = f"http://localhost:{o.net_port}", f"http://localhost:{o.api_port}"
        wait(lambda: NetSession(nb).get("/Account/Login"), 60, "the .NET app", net, out / "net.log")
        # Every login happens before the export: a login writes an audit row, and nothing after it writes.
        users = {n: NetSession(nb).login(n, p) for n, p in {**CUSTOMERS, **EMPLOYEES}.items()}
        mgr = NetSession(nb).login(*MANAGER)
        rows = export(o.catalog, out / "rows.json")
        api = subprocess.Popen(["mvn.cmd", "-q", "-f", str(o.api / "pom.xml"), "spring-boot:test-run", "-Dspring-boot.run.profiles=test-identity,rows",
                                f"-Dspring-boot.run.arguments=--server.port={o.api_port} --rows.file={(out / 'rows.json').as_posix()}"],
                               env={**os.environ, "JAVA_HOME": JDK}, stdout=open(out / "api.log", "wb"), stderr=subprocess.STDOUT)
        ids = {u["Name"]: u["Id"] for u in rows["Users"] if not u["DeletedAt"]}
        m = Api(ab, ids[MANAGER[0]], "MANAGER")
        wait(lambda: m.get("/api/audit-log")[1]["total"] == len(rows["AuditLogs"]), 90, "the Spring API", api, out / "api.log")

        jobs = []
        def later(cid, f): jobs.append((cid, f))
        def case(cid, n, s): later(cid, lambda: (n, s))
        for n in CUSTOMERS: case("customer-page:" + n, net_customer(users[n].get("/CustomerView")[1]), api_customer(Api(ab, ids[n], "CUSTOMER").get("/api/tickets/mine")[1]))
        for n in EMPLOYEES:
            a = Api(ab, ids[n], "EMPLOYEE")
            case("employee-page:" + n, net_employee(users[n].get("/EmployeeView")[1]), api_employee(a.get("/api/tickets/unassigned")[1], a.get("/api/tickets/assigned-to-me")[1]))
        home = mgr.get("/ManagerView")[1]
        un = [t for t in m.get("/api/tickets")[1] if t["assignee"] is None]  # managers read all tickets, not the employee's list
        case("manager-page:unassigned", [[c.text() for c in r.cells()] for r in home.one(id="UnassignedGrid").all("tr") if len(r.cells()) == 3],
             [[str(t["id"]), norm(t["description"]), (t["customer"] or {}).get("userName", "")] for t in un])
        for kind, box in (("employees", "ViewEmployeeDropDown"), ("customers", None)):
            select = home.one(id=box) if box else next(s for s in home.all("select") if (s.attrs.get("id") or "").lower() == "editcustomerdropdown")
            case("manager-page:active-" + kind, [[x.attrs["value"], x.text()] for x in select.all("option") if x.attrs.get("value")],
                 [[str(u["id"]), u["userName"]] for u in m.get(f"/api/{kind}?active=true")[1]])
        case("search-page:lists", net_lists(mgr.get("/TicketDetailView")[1]),
             {"tickets": [str(t["id"]) for t in m.get("/api/tickets")[1]],
              **{k: [[str(u["id"]), u["userName"], u["deleted"]] for u in m.get("/api/" + k)[1]] for k in ("customers", "employees")}})
        for i in [str(t["Id"]) for t in rows["Tickets"]] + ODD_IDS:
            later("ticket:" + i, lambda i=i: (net_ticket(mgr.get("/TicketDetailView?ticketSearch=Search&id=" + i)[1]), api_ticket(*m.get("/api/tickets/" + i))))
        for kind in ("Customer", "Employee"):
            k = kind.lower()
            for i in [str(u["Id"]) for u in rows["Users"] if u["Discriminator"] == kind] + ODD_IDS:
                later(f"{k}:{i}", lambda i=i, k=k, kind=kind: (net_person(mgr.get(f"/TicketDetailView?{k}Search=Search&{k}Id={i}")[1], kind),
                      api_person(*m.get(f"/api/{k}s/{i}"), m.get(f"/api/{k}s/{i}/tickets")[1])))
        for q in SEARCHES:
            e = urllib.parse.quote(q)
            case(f"comment-search:{q!r}", net_search(mgr.get("/TicketDetailView?commentSearch=Search&q=" + e)[1]), api_search(*m.get("/api/comments?q=" + e)))
        for f in FILTERS:
            for size in (10, 20):
                ent = f"&entityId={f}" if f else ""
                first = m.get(f"/api/audit-log?size={size}{ent}")[1]
                for pg in range(1, max(1, first["pageCount"]) + 2):  # one past the end: the page is clamped
                    path = f"?size={size}&page={pg}{ent}"
                    later(f"audit:{path}", lambda path=path: (net_audit(mgr.get("/AuditLogView" + path)[1]), api_audit(m.get("/api/audit-log" + path)[1])))
        case("metrics", net_metrics(mgr.get("/Metrics")[1]), api_metrics(m.get("/api/metrics")[1]))
        def run(job):
            n, s = job[1]()
            return {"id": job[0], "net": n, "spring": s, "differences": list(diff(n, s))}
        with ThreadPoolExecutor(4) as pool: cases = list(pool.map(run, jobs))
    finally:
        stop(net); stop(api)

    bad = [c for c in cases if c["differences"]]
    groups, kinds = {}, {}
    for c in cases:
        k = kinds.setdefault(c["id"].split(":")[0], [0, 0]); k[0] += 1; k[1] += bool(c["differences"])
        for d in c["differences"]:
            key = (c["id"].split(":")[0], re.sub(r"\[\d+\]", "[]", d["field"]), "missing from API" if d["spring"] == MISSING else "differs")
            groups.setdefault(key, []).append(c["id"])
    result = {"date": dt.datetime.now().isoformat(timespec="seconds"), "catalog": o.catalog, "daysShifted": shifted,
              "rows": {t: len(r) for t, r in rows.items()}, "cases": len(cases), "same": len(cases) - len(bad), "different": len(bad),
              "seconds": round(time.time() - started, 1), "byPage": {k: {"cases": v[0], "different": v[1]} for k, v in kinds.items()},
              "groups": [{"page": k[0], "field": k[1], "kind": k[2], "count": len(v), "cases": sorted(set(v))} for k, v in groups.items()]}
    (out / "summary.json").write_text(json.dumps(result, indent=1, ensure_ascii=False), encoding="utf-8")
    (out / "cases.json").write_text(json.dumps(cases, indent=1, ensure_ascii=False), encoding="utf-8")
    print(json.dumps({k: v for k, v in result.items() if k != "groups"}, indent=1))
    for x in result["groups"]: print(f"{x['page']:15} {x['field'] or '(whole)':28} {x['kind']:17} x{x['count']} in {len(x['cases'])} case(s), e.g. {x['cases'][0]}")
    return 1 if bad else 0


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    try: sys.exit(main())
    except Exception as e:
        import traceback; traceback.print_exc(); sys.exit(2)
