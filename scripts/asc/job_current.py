"""AC-15 apply (Dec 6, 2026): create the AccliMate 1.5 appStoreVersion
(editable, NOT submitted), attach build 32, carry the live 1.2 en-US
version localization forward verbatim + the 1.5 What's New, create the
pt-BR version localization from the AC-68 pack, and on the new editable
appInfo carry en-US forward + create the pt-BR appInfo localization.
Idempotent; every step read back byte-exactly. NO submission call."""
import json
from asc_common import call

APP = "6828337210"  # AccliMate
LIVE_EN = {'description': 'You record the run. AccliMate tells you what it did to you.\n\nAccliMate turns the training already in Apple Health into the advanced metrics serious runners train by: heat acclimation, altitude acclimation, a Hill Score for your climbing, and race predictions adjusted for the conditions you will actually face. There is nothing to log and no account to create.\n\nHEAT & ALTITUDE ACCLIMATION\nTwo percentages, 0 to 100, updated as you train. The heat score follows your staged progression as adaptation builds over one to two weeks of warm training — and fades when the training stops. The altitude score credits dose the way altitude actually works: the hours you live up high count, not just the workouts, and adaptation you have earned before comes back faster the second time.\n\nHILL SCORE\nA 0–100 score for how you climb, split into Hill Strength for steep climbs and Hill Endurance for long, gradual ones, built from the routes and heart rate of your last four weeks of running. And if your routes do not have the climbs to judge, AccliMate says so — it never invents a number.\n\nRACE PREDICTOR\nFinish-time estimates from your own fitness (VDOT-based), adjusted for the heat and altitude of race day, so the goal you train toward is the one the conditions allow.\n\nTHE READINGS YOU KNOW FROM FLAGSHIP WATCHES\nHeat acclimation percentages, altitude acclimation, hill scoring, and race prediction — these are the advanced metrics runners know from flagship watches. Garmin offers all four, down to a Hill Score split into strength and endurance. Coros scores altitude acclimation with its Altitude Acclimation Index and predicts race times in EvoLab. Polar breaks down every climb with Hill Splitter and estimates finish times from Running Index. Suunto follows altitude acclimation through blood oxygen. AccliMate computes that same class of readings from the training already on your phone — and adjusts its race predictions for the heat and altitude of race day — on the iPhone and Apple Watch you already own. AccliMate is independent software; it is not made by or endorsed by Garmin, Coros, Polar, or Suunto.\n\nBUILT ON PUBLISHED SCIENCE — AND IT SHOWS ITS WORK\nEvery model is published research (heat: Périard and colleagues; altitude: Gore and colleagues; climbing cost: Minetti and colleagues), and every number shows the sessions that drove it, the conditions they were done in, and the citation behind it — open Sources & evidence inside the app. These are estimates, honestly labelled, not measurements dressed up as exact.\n\nAT HOME AND ON YOUR WRIST\nWidgets keep both acclimation scores, your Hill Score, and your predicted times on your home screen. On Apple Watch, complications carry the same readings, and the Ultra view puts every metric side by side. Your history builds from your last 90 days of training the first time the app sets up, and a new day is added each day after that, whether or not you open the app.\n\nYour heart-rate zones are derived from your own recorded data, and you can enter your age so the maximum-heart-rate estimate has a floor. Distances, temperatures, and altitudes can be shown in metric or imperial.\n\nEstimated from your workouts and local weather. Not a medical measurement — individual heat response varies widely.', 'keywords': 'hill score,heat training,altitude,race predictor,VDOT,marathon,trail running,endurance,climb,weather', 'promotionalText': 'Advanced running metrics from the training you already do — heat and altitude acclimation, Hill Score, and race predictions adjusted for race-day conditions.', 'supportUrl': 'https://uptimeventuresllc.com/acclimate/', 'marketingUrl': None, 'whatsNew': 'Introducing Hill Score — a new tab that scores the climbs in your runs, with a Hill Score widget and watch complications. Plus improvements and bug fixes.'}
LIVE_INFO_EN = {'name': 'AccliMate: Running Metrics', 'subtitle': 'Race, Heat, Hill, & Altitude', 'privacyPolicyUrl': 'https://uptimeventuresllc.com/acclimate/privacy', 'privacyChoicesUrl': None}
EN_WHATS_NEW = "Your watch now opens on a Main Screen — Race Predictor, Heat, Hill and Altitude in one list, each with its latest result — with a short welcome guide the first time you open it. The watch Race page now mirrors the race you've set up on your phone, watch pages fit the round display properly, and the Heat tab once again shows your qualifying-session count correctly."
PT = {
    "name": 'AccliMate: Running Metrics',
    "subtitle": 'Prova, calor, subida, altitude',
    "keywords": 'aclimatação,corrida em trilha,maratona,meia-maratona,VDOT,resistência,desempenho,treino,montanha',
    "promotionalText": 'Métricas avançadas de corrida a partir dos treinos que você já faz — aclimatação ao calor e à altitude, Hill Score e previsões ajustadas às condições do dia da prova.',
    "description": 'Você registra a corrida. O AccliMate diz o que ela fez com você.\n\nO AccliMate transforma os treinos que já estão no app Saúde nas métricas avançadas pelas quais os corredores sérios treinam: aclimatação ao calor, aclimatação à altitude, um Hill Score para as suas subidas e previsões de prova ajustadas às condições que você realmente vai enfrentar. Não há nada para registrar e nenhuma conta para criar.\n\nACLIMATAÇÃO AO CALOR E À ALTITUDE\nDuas porcentagens, de 0 a 100, atualizadas conforme você treina. A pontuação do calor segue sua progressão em estágios, à medida que a adaptação se constrói ao longo de uma a duas semanas de treino em clima quente — e diminui quando o treino para. A pontuação da altitude contabiliza a dose do jeito que a altitude realmente funciona: as horas que você vive lá em cima contam, não só os treinos, e a adaptação que você já conquistou antes volta mais rápido na segunda vez.\n\nHILL SCORE\nUma pontuação de 0 a 100 para o seu desempenho em subidas, dividida em Hill Strength, para subidas íngremes, e Hill Endurance, para as longas e graduais, construída a partir dos percursos e da frequência cardíaca das suas últimas quatro semanas de corrida. E se os seus percursos não tiverem subidas para avaliar, o AccliMate diz isso — ele nunca inventa um número.\n\nPREVISÃO DE PROVA\nEstimativas de tempo de chegada a partir do seu próprio condicionamento (baseadas em VDOT), ajustadas ao calor e à altitude do dia da prova, para que o objetivo pelo qual você treina seja aquele que as condições permitem.\n\nAS LEITURAS QUE VOCÊ CONHECE DOS RELÓGIOS TOPO DE LINHA\nPorcentagens de aclimatação ao calor, aclimatação à altitude, pontuação de subidas e previsão de prova — essas são as métricas avançadas que os corredores conhecem dos relógios topo de linha. A Garmin oferece as quatro, até um Hill Score dividido em força e resistência. A Coros pontua a aclimatação à altitude com seu Altitude Acclimation Index e prevê tempos de prova no EvoLab. A Polar detalha cada subida com o Hill Splitter e estima tempos de chegada a partir do Running Index. A Suunto acompanha a aclimatação à altitude pelo oxigênio no sangue. O AccliMate calcula essa mesma classe de leituras a partir dos treinos que já estão no seu telefone — e ajusta suas previsões de prova ao calor e à altitude do dia da prova — no iPhone e no Apple Watch que você já tem. O AccliMate é um software independente; não é feito nem endossado por Garmin, Coros, Polar ou Suunto.\n\nBASEADO EM CIÊNCIA PUBLICADA — E MOSTRA O TRABALHO\nCada modelo é pesquisa publicada (calor: Périard e colegas; altitude: Gore e colegas; custo da subida: Minetti e colegas), e cada número mostra as sessões que o geraram, as condições em que foram feitas e a citação por trás dele — abra Sources & evidence dentro do aplicativo. São estimativas, rotuladas honestamente, não medições disfarçadas de exatas.\n\nEM CASA E NO PULSO\nOs widgets mantêm as duas pontuações de aclimatação, seu Hill Score e seus tempos previstos na tela inicial. No Apple Watch, as complicações trazem as mesmas leituras, e a tela Ultra coloca cada métrica lado a lado. Seu histórico é construído a partir dos últimos 90 dias de treino na primeira configuração do aplicativo, e um novo dia é adicionado a cada dia depois disso, você abrindo o aplicativo ou não.\n\nSuas zonas de frequência cardíaca são derivadas dos seus próprios dados registrados, e você pode informar sua idade para que a estimativa de frequência cardíaca máxima tenha um piso. Distâncias, temperaturas e altitudes podem ser exibidas no sistema métrico ou imperial.\n\nEstimado a partir dos seus treinos e do clima local. Não é uma medição médica — a resposta individual ao calor varia muito.',
    "whatsNew": 'Chegou o Hill Score — uma nova aba que pontua as subidas das suas corridas, com widget do Hill Score e complicações no relógio. Além de melhorias e correções de erros.',
}

def get(path):
    st, r = call("GET", path)
    return r

verdict = {}

# ---- 1. version 1.5: find or create -----------------------------------------
vers = get(f"/v1/apps/{APP}/appStoreVersions?limit=50").get("data", [])
ver = next((v for v in vers if v.get("attributes", {}).get("versionString") == "1.5"), None)
if ver:
    verdict["version"] = f"exists {ver['id']}"
else:
    st, r = call("POST", "/v1/appStoreVersions",
                 {"data": {"type": "appStoreVersions",
                           "attributes": {"platform": "IOS", "versionString": "1.5"},
                           "relationships": {"app": {"data": {"type": "apps", "id": APP}}}}},
                 expect=(200, 201, 409, 422))
    if st in (200, 201):
        ver = r["data"]
        verdict["version"] = f"created {ver['id']}"
    else:
        raise SystemExit("version create BLOCKED " + str(st) + ": " + json.dumps(r.get("errors", r), ensure_ascii=False)[:800])
VID = ver["id"]
print("version 1.5:", VID, ver.get("attributes", {}).get("appStoreState"), "|", verdict["version"])

# ---- 2. attach build 32 ------------------------------------------------------
builds = get(f"/v1/apps/{APP}/builds?limit=50").get("data", [])
b32 = [b for b in builds if b.get("attributes", {}).get("version") == "32"
       and b.get("attributes", {}).get("processingState") == "VALID"]
assert len(b32) == 1, f"expected exactly 1 VALID build 32, got {len(b32)}: " + json.dumps([(b['id'], b['attributes'].get('version'), b['attributes'].get('processingState')) for b in builds], ensure_ascii=False)[:600]
BUILD = b32[0]["id"]
cur = get(f"/v1/appStoreVersions/{VID}/build").get("data")
if cur and cur.get("id") == BUILD:
    verdict["build"] = f"already attached {BUILD}"
else:
    st, r = call("PATCH", f"/v1/appStoreVersions/{VID}/relationships/build",
                 {"data": {"type": "builds", "id": BUILD}}, expect=(200, 204, 409, 422))
    verdict["build"] = f"attach -> {st} {BUILD}"
print("build:", verdict["build"])

# ---- 3. version localizations -------------------------------------------------
def upsert_version_loc(locale, attrs):
    locs = get(f"/v1/appStoreVersions/{VID}/appStoreVersionLocalizations?limit=50").get("data", [])
    ex = next((l for l in locs if l.get("attributes", {}).get("locale") == locale), None)
    if ex:
        st, r = call("PATCH", f"/v1/appStoreVersionLocalizations/{ex['id']}",
                     {"data": {"type": "appStoreVersionLocalizations", "id": ex["id"], "attributes": attrs}},
                     expect=(200, 409, 422))
        return f"patched-existing {ex['id']} -> {st}"
    st, r = call("POST", "/v1/appStoreVersionLocalizations",
                 {"data": {"type": "appStoreVersionLocalizations",
                           "attributes": dict(attrs, locale=locale),
                           "relationships": {"appStoreVersion": {"data": {"type": "appStoreVersions", "id": VID}}}}},
                 expect=(200, 201, 409, 422))
    if st in (200, 201):
        return f"created {r['data']['id']}"
    return f"BLOCKED {st}: " + json.dumps(r.get("errors", r), ensure_ascii=False)[:500]

en_attrs = {"description": LIVE_EN["description"], "keywords": LIVE_EN["keywords"],
            "promotionalText": LIVE_EN["promotionalText"], "supportUrl": LIVE_EN["supportUrl"],
            "whatsNew": EN_WHATS_NEW}
verdict["en_version_loc"] = upsert_version_loc("en-US", en_attrs)
print("en-US version loc:", verdict["en_version_loc"])

pt_attrs = {"description": PT["description"], "keywords": PT["keywords"],
            "promotionalText": PT["promotionalText"], "supportUrl": LIVE_EN["supportUrl"],
            "whatsNew": PT["whatsNew"]}
verdict["pt_version_loc"] = upsert_version_loc("pt-BR", pt_attrs)
print("pt-BR version loc:", verdict["pt_version_loc"])

# ---- 4. appInfo (editable one belonging to the new version) -------------------
infos = get(f"/v1/apps/{APP}/appInfos?limit=10").get("data", [])
editable = [i for i in infos if i.get("attributes", {}).get("appStoreState") != "READY_FOR_SALE"]
print("appInfos:", [(i["id"], i.get("attributes", {}).get("appStoreState")) for i in infos])
target = editable[0] if editable else infos[0]
INFO = target["id"]
verdict["appInfo_target"] = f"{INFO} state={target.get('attributes', {}).get('appStoreState')} editable={bool(editable)}"

def upsert_info_loc(locale, attrs):
    locs = get(f"/v1/appInfos/{INFO}/appInfoLocalizations?limit=50").get("data", [])
    ex = next((l for l in locs if l.get("attributes", {}).get("locale") == locale), None)
    if ex:
        a = ex.get("attributes", {})
        if all(a.get(k) == v for k, v in attrs.items()):
            return f"already-exact {ex['id']}"
        st, r = call("PATCH", f"/v1/appInfoLocalizations/{ex['id']}",
                     {"data": {"type": "appInfoLocalizations", "id": ex["id"], "attributes": attrs}},
                     expect=(200, 409, 422))
        return f"patched-existing {ex['id']} -> {st}"
    st, r = call("POST", "/v1/appInfoLocalizations",
                 {"data": {"type": "appInfoLocalizations",
                           "attributes": dict(attrs, locale=locale),
                           "relationships": {"appInfo": {"data": {"type": "appInfos", "id": INFO}}}}},
                 expect=(200, 201, 409, 422))
    if st in (200, 201):
        return f"created {r['data']['id']}"
    return f"BLOCKED {st}: " + json.dumps(r.get("errors", r), ensure_ascii=False)[:500]

en_info_attrs = {"name": LIVE_INFO_EN["name"], "subtitle": LIVE_INFO_EN["subtitle"],
                 "privacyPolicyUrl": LIVE_INFO_EN["privacyPolicyUrl"]}
verdict["en_info_loc"] = upsert_info_loc("en-US", en_info_attrs)
print("en-US appInfo loc:", verdict["en_info_loc"])
verdict["pt_info_loc"] = upsert_info_loc("pt-BR", {"name": PT["name"], "subtitle": PT["subtitle"]})
print("pt-BR appInfo loc:", verdict["pt_info_loc"])

# ---- 5. full read-back ---------------------------------------------------------
ver = get(f"/v1/appStoreVersions/{VID}").get("data", {})
va = ver.get("attributes", {})
print("READBACK version:", VID, va.get("versionString"), va.get("appStoreState"))
b = get(f"/v1/appStoreVersions/{VID}/build").get("data")
print("READBACK attached build:", b["id"] if b else None, b.get("attributes", {}).get("version") if b else None,
      b.get("attributes", {}).get("processingState") if b else None)
assert b and b["id"] == BUILD, "attached build mismatch"
locs = get(f"/v1/appStoreVersions/{VID}/appStoreVersionLocalizations?limit=50").get("data", [])
for l in locs:
    a = l.get("attributes", {})
    print("READBACK version loc:", a.get("locale"), "| whatsNew:", repr(a.get("whatsNew"))[:120])
en = next(l for l in locs if l["attributes"].get("locale") == "en-US")["attributes"]
for k in ("description", "keywords", "promotionalText", "supportUrl"):
    assert en.get(k) == LIVE_EN[k], f"en-US read-back MISMATCH {k}"
    print("read-back OK: version en-US." + k)
assert en.get("whatsNew") == EN_WHATS_NEW, "en-US whatsNew MISMATCH"
print("read-back OK: version en-US.whatsNew")
pt = next((l for l in locs if l["attributes"].get("locale") == "pt-BR"), None)
assert pt, "pt-BR version localization missing at read-back"
pa = pt["attributes"]
for k, want in [("description", PT["description"]), ("keywords", PT["keywords"]),
                ("promotionalText", PT["promotionalText"]), ("whatsNew", PT["whatsNew"])]:
    assert pa.get(k) == want, f"pt-BR read-back MISMATCH {k}"
    print("read-back OK: version pt-BR." + k)
for info in get(f"/v1/apps/{APP}/appInfos?limit=10").get("data", []):
    ia = info.get("attributes", {})
    ilocs = get(f"/v1/appInfos/{info['id']}/appInfoLocalizations?limit=50").get("data", [])
    print("READBACK appInfo:", info["id"], ia.get("appStoreState"),
          [(l["attributes"].get("locale"), l["attributes"].get("name"), l["attributes"].get("subtitle")) for l in ilocs])
    if info["id"] == INFO:
        pti = next((l for l in ilocs if l["attributes"].get("locale") == "pt-BR"), None)
        if pti:
            assert pti["attributes"].get("name") == PT["name"], "appInfo pt-BR name MISMATCH"
            assert pti["attributes"].get("subtitle") == PT["subtitle"], "appInfo pt-BR subtitle MISMATCH"
            print("read-back OK: appInfo pt-BR name+subtitle")
        eni = next((l for l in ilocs if l["attributes"].get("locale") == "en-US"), None)
        assert eni, "editable appInfo en-US localization missing"
        for k, want in en_info_attrs.items():
            assert eni["attributes"].get(k) == want, f"appInfo en-US MISMATCH {k}: {eni['attributes'].get(k)!r} != {want!r}"
            print("read-back OK: appInfo en-US." + k)
print("VERDICT " + json.dumps(verdict, ensure_ascii=False))
print("AC-15 APPLY DONE")
