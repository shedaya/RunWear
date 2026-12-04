"""READ-ONLY: ASC sales reports with the account vendor number.

Pulls DAILY SUMMARY reports for vendor 95048781 (Uptime Ventures LLC):
  - SUBSCRIPTION_EVENT v1_3  (trial starts, subscribes, offer-code events)
  - SUBSCRIPTION v1_3        (active trial / paid subscription counts)
for 2026-11-24 .. 2026-12-04. Prints each report's full TSV plus a parsed
per-app/per-event count summary. GET only; a 404 for a date means Apple
has not published that day's report yet (24-48h lag) and is reported as
NOT_YET_AVAILABLE, never as zero activity.
"""
import gzip, sys, urllib.parse, urllib.request, urllib.error
from collections import Counter
from asc_common import token, BASE

VENDOR = "95048781"
DATES = ["2026-11-24", "2026-11-25", "2026-11-26", "2026-11-27",
         "2026-11-28", "2026-11-29", "2026-11-30", "2026-12-01",
         "2026-12-02", "2026-12-03", "2026-12-04"]
APP_NAMES = {"6827973343": "RunWear", "6826923693": "JetGuide",
             "6828337210": "AccliMate"}


def fetch(report_type, date):
    params = {
        "filter[frequency]": "DAILY",
        "filter[reportDate]": date,
        "filter[reportSubType]": "SUMMARY",
        "filter[reportType]": report_type,
        "filter[vendorNumber]": VENDOR,
        "filter[version]": "1_3",
    }
    url = BASE + "/v1/salesReports?" + urllib.parse.urlencode(params)
    req = urllib.request.Request(url, method="GET")
    req.add_header("Authorization", "Bearer " + token())
    req.add_header("Accept", "application/a-gzip, */*")
    try:
        with urllib.request.urlopen(req, timeout=90) as resp:
            return resp.status, resp.read()
    except urllib.error.HTTPError as e:
        return e.code, e.read()
    except Exception as e:  # noqa: BLE001
        return -1, str(e).encode()


def parse_tsv(text):
    lines = [ln for ln in text.splitlines() if ln.strip()]
    if not lines:
        return [], []
    header = lines[0].split("\t")
    rows = [dict(zip(header, ln.split("\t"))) for ln in lines[1:]]
    return header, rows


for rtype in ("SUBSCRIPTION_EVENT", "SUBSCRIPTION"):
    for date in DATES:
        status, data = fetch(rtype, date)
        label = f"{rtype} {date}"
        if status != 200:
            note = "NOT_YET_AVAILABLE" if status == 404 else f"HTTP_{status}"
            body = data[:300].decode("utf-8", "replace") if data else ""
            print(f"\n### {label} -> {status} {note} {body}")
            continue
        try:
            text = gzip.decompress(data).decode("utf-8", "replace")
        except Exception:
            text = data.decode("utf-8", "replace")
        header, rows = parse_tsv(text)
        print(f"\n### {label} -> 200 rows={len(rows)}")
        print("HEADER: " + " | ".join(header))
        for r in rows:
            print("ROW: " + " | ".join(f"{k}={v}" for k, v in r.items()))
        if rtype == "SUBSCRIPTION_EVENT" and rows:
            c = Counter()
            for r in rows:
                app = APP_NAMES.get(r.get("App Apple ID", ""), r.get("App Apple ID", "?"))
                c[(app, r.get("Event", "?"),
                   r.get("Subscription Offer Type", "") or "-",
                   r.get("Subscription Name", "?"))] += 1
            for k in sorted(c):
                print(f"SUMMARY {date} {k}: {c[k]}")
        if rtype == "SUBSCRIPTION" and rows:
            for r in rows:
                app = APP_NAMES.get(r.get("App Apple ID", ""), r.get("App Apple ID", "?"))
                keys = {k: v for k, v in r.items()
                        if "Active" in k or "Trial" in k or "Subscription" in k}
                print(f"SUMMARY {date} {app}: {keys}")

print("\nDONE")
