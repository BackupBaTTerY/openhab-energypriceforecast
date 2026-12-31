"""Look at the binding in a real openHAB: check the values, take pictures."""
import base64, json, re, sys, time, traceback, urllib.request
from datetime import datetime, timedelta, timezone
from pathlib import Path
from playwright.sync_api import sync_playwright

OH = "http://localhost:8080"
OUT = Path("shots"); OUT.mkdir(exist_ok=True)
bad = []

PASSWORD = "test-only-in-ci"
BASIC = "Basic " + base64.b64encode(f"admin:{PASSWORD}".encode()).decode()

def call(method, path, data=None):
    h = {"Authorization": BASIC, "Accept": "application/json, */*"}
    if data is not None: h["Content-Type"] = "application/json"
    with urllib.request.urlopen(urllib.request.Request(OH + path, None if data is None else json.dumps(data).encode(), h, method=method), timeout=30) as r:
        t = r.read().decode()
    return json.loads(t) if t and t[0] in "[{" else t

def check(name, ok, seen=""):
    print("ok    " if ok else "FEHLER", name, seen)
    if not ok: bad.append(name)

def wait(what, seconds, f):
    end = time.time() + seconds
    while time.time() < end:
        try:
            v = f()
            if v: return v
        except Exception: pass
        time.sleep(2)
    print("nicht gekommen:", what); return None

def register():
    """The first visitor of a fresh openHAB names the administrator."""
    with sync_playwright() as p:
        b = p.chromium.launch(); g = b.new_page(locale="de-DE")
        g.goto(OH + "/"); g.wait_for_selector("input[name=password_repeat]", timeout=15000)
        g.fill("input[name=username]", "admin"); g.fill("input[name=password]", PASSWORD); g.fill("input[name=password_repeat]", PASSWORD)
        g.keyboard.press("Enter"); g.wait_for_timeout(4000); b.close()
    return True

wait("REST", 240, lambda: urllib.request.urlopen(OH + "/rest/", timeout=5).status == 200)
wait("Benutzer", 90, register)
wait("Anmeldung", 90, lambda: call("GET", "/rest/things") is not None)
print("openHAB", call("GET", "/rest/").get("runtimeInfo"))
things = wait("Things", 120, lambda: [t for t in call("GET", "/rest/things") if t["UID"] == "energypriceforecast:forecast:home" and t["statusInfo"]["status"] == "ONLINE"])
things = {t["UID"].split(":")[-1]: t for t in call("GET", "/rest/things")}
for n, t in things.items(): print("Thing", n, t["statusInfo"], t.get("properties"))
check("Thing online", things.get("home", {}).get("statusInfo", {}).get("status") == "ONLINE")
check("Finnland online", things.get("finland", {}).get("statusInfo", {}).get("status") == "ONLINE")
check("fehlende Postleitzahl erklärt", "Postleitzahl" in str(things.get("unfinished", {}).get("statusInfo", {}).get("description")))
wait("Regel", 60, lambda: call("GET", "/rest/items/Rule_Result")["state"] != "NULL")
items = {i["name"]: i["state"] for i in call("GET", "/rest/items")}
for n, s in items.items(): print("  ", n, "=", s)
check("Währung", items["Price"].endswith("EUR/kWh"), items["Price"])
for n in items: check("Wert " + n, items[n] not in ("NULL", "UNDEF"))
check("Rat", items["Advice"] in ("WAIT", "CHARGE_SOON"), items["Advice"])
check("Neues", items["News_Title"] == "Erfundene Meldung" and items["News_Date"].startswith("2026-12-15"), items["News_Date"])
local = datetime.now(__import__("zoneinfo").ZoneInfo("Europe/Berlin")); m = local.hour * 60 + local.minute
rate = 0.01 if m >= 1320 or m < 360 else 0.13 if 1035 <= m < 1245 else 0.08
seen, spot = (float(items[n].split()[0]) for n in ("Grid_Price", "Grid_Spot"))
if min(abs(m - x) for x in (0, 360, 1035, 1245, 1320, 1440)) > 3:
    expected = (spot + (0.05 if local.date().isoformat() < "2027-01-02" else 0.04) + rate) * 1.19
    check("Netzentgelt der Uhrzeit", abs(seen - expected) < 1e-5, (seen, round(expected, 6)))
# Settings changed in the interface have to take effect without a restart.
made = "energypriceforecast:forecast:made"
state = lambda: call("GET", f"/rest/things/{made}")["statusInfo"]
call("POST", "/rest/things", {"UID": made, "thingTypeUID": "energypriceforecast:forecast", "label": "Von Hand", "configuration": {"market": "DE", "prices": "own", "gridPeak": 0.1, "gridPeakTimes": "17 Uhr"}})
check("falsche Uhrzeit erklärt", wait("Status", 30, lambda: "22:00-06:00" in str(state().get("description"))), state())
call("PUT", f"/rest/things/{made}/config", {"market": "DE", "prices": "own", "gridPeak": 0.1, "gridPeakTimes": "17:00-20:00"})
check("Einstellung geändert, online", wait("Status", 40, lambda: state()["status"] == "ONLINE"), state())
now = datetime.now(timezone.utc)
q = f"?starttime={now:%Y-%m-%dT%H:%M:%SZ}&endtime={now + timedelta(days=11):%Y-%m-%dT%H:%M:%SZ}&serviceId=inmemory"
for n, least in (("Price", 800), ("Price_Low", 800), ("Price_High", 800), ("CO2", 200)):
    d = wait("Reihe " + n, 240 if n == "Price" else 40, lambda: (lambda r: r if len(r["data"]) >= least else None)(call("GET", f"/rest/persistence/items/{n}{q}"))) or call("GET", f"/rest/persistence/items/{n}{q}")
    check("Reihe " + n, len(d["data"]) >= least, len(d["data"]))
print("Kanäle:", len(things["home"]["channels"]))

def series(item, name, color, width=2, **extra):
    return {"component": "oh-time-series", "config": {"item": item, "name": name, "service": "inmemory", "type": "line", "gridIndex": 0, "xAxisIndex": 0, "yAxisIndex": 0, "showSymbol": False, "noItemState": True, "color": color, "lineStyle": {"width": width}, **extra}}
page = {"uid": "strompreis", "component": "oh-chart-page", "config": {"label": "Strompreis", "period": "9D", "future": True, "sidebar": True},
        "slots": {"grid": [{"component": "oh-chart-grid", "config": {"containLabel": True}}],
                  "xAxis": [{"component": "oh-time-axis", "config": {"gridIndex": 0}}],
                  "yAxis": [{"component": "oh-value-axis", "config": {"gridIndex": 0, "name": "EUR/kWh"}}],
                  "tooltip": [{"component": "oh-chart-tooltip", "config": {"confine": True, "smartFormatter": True}}],
                  "legend": [{"component": "oh-chart-legend", "config": {"bottom": 3, "type": "scroll"}}],
                  "series": [series("Price_High", "Spanne oben", "#93c5fd", 1), series("Price_Low", "Spanne unten", "#93c5fd", 1), series("Price", "Preis", "#2563eb", 2)]}}
call("POST", "/rest/ui/components/ui:page", page)

with sync_playwright() as p:
    b = p.chromium.launch(); c = b.new_context(viewport={"width": 1280, "height": 900}, locale="de-DE", timezone_id="Europe/Berlin"); g = c.new_page()
    def shot(n, full=False): g.wait_for_timeout(1500); g.screenshot(path=str(OUT / f"{n}.png"), full_page=full)
    try:
        g.goto(OH + "/"); g.wait_for_timeout(5000); shot("0_start")
        g.fill("input[name=username]", "admin"); g.fill("input[name=password]", PASSWORD); g.keyboard.press("Enter"); g.wait_for_timeout(6000)
        shot("2_nach_anmeldung")
        g.goto(OH + "/page/strompreis"); g.wait_for_timeout(9000); shot("1_diagramm")
        g.goto(OH + "/settings/things/energypriceforecast:forecast:home"); g.wait_for_timeout(6000); shot("3_thing")
        g.locator(".tab-link").filter(has_text=re.compile("Channels|Kanäle")).first.click(); g.wait_for_timeout(2500); shot("4_kanaele")
        g.set_viewport_size({"width": 1280, "height": 2600}); shot("5_kanaele_lang")
        g.goto(OH + "/settings/things/energypriceforecast:news:news"); g.wait_for_timeout(5000); shot("7_neues")
        g.goto(OH + "/settings/things/energypriceforecast:forecast:grid"); g.wait_for_timeout(5000)
        for box in g.locator("text=/Show advanced|Erweiterte|advanced/i").all():
            try: box.click(timeout=1500)
            except Exception: pass
        shot("8_netzentgelt")
        g.goto(OH + "/settings/things/add/energypriceforecast/energypriceforecast:forecast"); g.wait_for_timeout(5000); shot("6_neu")
    except Exception: traceback.print_exc(); shot("fehler"); bad.append("Bilder")
    b.close()
print("FEHLER:" if bad else "alles gut", bad); sys.exit(bool(bad))
