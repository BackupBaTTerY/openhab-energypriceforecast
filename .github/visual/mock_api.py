"""A stand-in for the API: its answer format, invented prices."""
import copy, json, math
from datetime import datetime, timedelta, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, urlparse
from zoneinfo import ZoneInfo

T = json.loads((Path(__file__).parent / "templates.json").read_text(encoding="utf-8"))
NEW_ONLY = {"EE", "LV", "LT", "IE"}
# Invented, in the shape of the figures for "charge or wait".
RATES = {"available": True, "unit": "EUR/kWh", "minimum_hit_rate": .75, "views": [{"from_hours": 0, "steps": [
    {"forecast_saving_from": a, "hit_rate": b, "mean_saving": c} for a, b, c in ((0, .5, -.002), (.02, .7, .009), (.04, .85, .026))]}]}
NEWS = {"schema": 1, "items": [{"date": "2026-12-15", "title": "Erfundene Meldung", "summary": "Nur für die Prüfung.", "url": "https://example.org"}]}
ZONES = {"EE": "Europe/Tallinn", "NO2": "Europe/Oslo", "FI": "Europe/Helsinki"}
iso = lambda t: t.strftime("%Y-%m-%dT%H:%M:%SZ")

def price(t, market):
    """Invented: a usual winter day, and for DE a windy night three days ahead."""
    local = t.astimezone(ZoneInfo("Europe/Berlin"))
    h = local.hour + local.minute / 60
    ahead = (local.date() - datetime.now(ZoneInfo("Europe/Berlin")).date()).days
    value = 0.108 - 0.022 * math.cos((h - 3) / 24 * 2 * math.pi) + 0.03 * math.exp(-((h - 18) / 2) ** 2)
    if market == "DE" and ahead >= 2:
        value -= 0.066 * math.exp(-(((ahead - 3) * 24 + h - 3) / 14) ** 2)
    if market == "NL" and ahead >= 2:
        value -= 0.012 * math.exp(-(((ahead - 3) * 24 + h - 3) / 14) ** 2)
    return round(value, 5)


def answer(version, kind, market, hours, key):
    d = copy.deepcopy(T[version][kind])
    now = datetime.now(timezone.utc)
    zone = ZoneInfo(ZONES.get(market, "Europe/Berlin"))
    local = now.astimezone(zone).replace(hour=0, minute=0, second=0, microsecond=0)
    midnight = local.astimezone(timezone.utc)
    allowed = (240 if version == "v2" else 120) if key else 48
    end = min(now + timedelta(hours=min(hours, allowed)), midnight + timedelta(days=10 if version == "v2" else 6))
    end = end.replace(minute=0, second=0, microsecond=0)
    published = midnight if market in NEW_ONLY else midnight + timedelta(days=2)
    start = now.replace(minute=now.minute // 15 * 15, second=0, microsecond=0)
    entries, t = [], start
    while t < end:
        real = t < published
        e = {"start": iso(t), "end": iso(t + timedelta(minutes=15)), "value": price(t, market), "unit": "EUR/kWh",
             "source": "day_ahead" if real else "forecast", "slot_minutes": 15}
        if version == "v2":
            width = 0.015 + 0.005 * (t - now).days
            e["value_low"] = None if real else round(e["value"] - width, 5)
            e["value_high"] = None if real else round(e["value"] + width * 1.3, 5)
        entries.append(e)
        t += timedelta(minutes=15)
    co2, t = [], now.replace(minute=0, second=0, microsecond=0)
    while t < end:
        co2.append({"start": iso(t), "end": iso(t + timedelta(hours=1)), "value": round(3000 * price(t, market) + 50, 1),
                    "unit": "gCO2/kWh", "source": "forecast"})
        t += timedelta(hours=1)
    text = json.dumps(d)
    shift = (now.date() - datetime(2026, 12, 22).date()).days
    d = json.loads(text)
    def move(o):
        if isinstance(o, dict): return {k: move(v) for k, v in o.items()}
        if isinstance(o, list): return [move(v) for v in o]
        if isinstance(o, str) and o.startswith("2026-12-") and "T" in o:
            return iso(datetime.fromisoformat(o.replace("Z", "+00:00")) + timedelta(days=shift))
        return o
    d = move(d)
    d["country"], d["timezone"], d["generated_at"] = market, zone.key, iso(now)
    m = d["meta"]
    m.update(plan="private_pro" if key else "free", allowed_horizon_hours=allowed, requested_horizon_hours=hours,
             used_horizon_hours=int((end - now).total_seconds() // 3600), api_key_state="valid" if key else "missing")
    if kind == "prices":
        d["entries"] = entries
        d["assumptions"] = {"country": market, "vat_percent": 19.0}
        d["source"]["published_until"] = None if market in NEW_ONLY else iso(published)
        if version == "v2":
            d["source"]["limited_from"] = iso(midnight + timedelta(days=6)) if market == "NO2" else None
    else:
        d["wait_or_charge"] = RATES
        d["series"] = {"price": entries, "co2": co2}
        n = 16
        for block, rows, size in ((d["price"], entries, n), (d["co2"], co2, n // 4)):
            best = min(range(len(rows) - size + 1), key=lambda i: sum(r["value"] for r in rows[i:i + size]))
            block["best_window"].update(start=rows[best]["start"], end=rows[best + size - 1]["end"],
                                        average_value=round(sum(r["value"] for r in rows[best:best + size]) / size, 5))
        d["source"]["price"]["published_until"] = iso(published)
        d["flat"].update(current_price=entries[0]["value"], current_price_source=entries[0]["source"],
                         current_co2_g_kwh=co2[0]["value"])
    return d

class H(BaseHTTPRequestHandler):
    def do_GET(self):
        u = urlparse(self.path); q = {k: v[0] for k, v in parse_qs(u.query).items()}
        parts = u.path.strip("/").split("/")
        if parts[0] == "updates":
            print("news", parts[-1], flush=True)
            return self.reply(200, NEWS)
        market = (q.get("country") or q.get("market") or "DE").upper()
        key = self.headers.get("X-API-Key") or self.headers.get("Authorization")
        code, body = 200, {}
        if parts[1] == "v1" and market in NEW_ONLY:
            code, body = 400, {"error": "unsupported_market"}
        else:
            body = answer(parts[1], parts[-1], market, int(q.get("hours", q.get("horizon_hours", 48))), key)
        print(parts[1], parts[-1], market, q, "key" if key else "-", flush=True)
        self.reply(code, body)

    def reply(self, code, body):
        raw = json.dumps(body).encode()
        self.send_response(code); self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(raw))); self.end_headers(); self.wfile.write(raw)
    def log_message(self, *a): pass

if __name__ == "__main__":
    ThreadingHTTPServer(("127.0.0.1", 9000), H).serve_forever()
