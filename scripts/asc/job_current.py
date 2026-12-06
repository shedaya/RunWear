"""AC-68 apply v2 (Dec 6, 2026): v1 died on a 409 from POST
/v1/appInfoLocalizations (ENTITY_ERROR.RELATIONSHIP.INVALID - the live
READY_FOR_SALE appInfo refuses a new localization relationship via API).
v2 attempts BOTH creations independently (409 captured, not fatal),
read-backs whatever exists byte-exactly, and prints a structured verdict
so the next step is decided on facts."""
import json
from asc_common import call

APP = "6828337210"  # AccliMate
SUPPORT_URL = "https://uptimeventuresllc.com/acclimate/"
NAME = "AccliMate: Running Metrics"
SUBTITLE = "Prova, calor, subida, altitude"
KEYWORDS = "aclimatação,corrida em trilha,maratona,meia-maratona,VDOT,resistência,desempenho,treino,montanha"
PROMO = "Métricas avançadas de corrida a partir dos treinos que você já faz — aclimatação ao calor e à altitude, Hill Score e previsões ajustadas às condições do dia da prova."
WHATS_NEW = "Chegou o Hill Score — uma nova aba que pontua as subidas das suas corridas, com widget do Hill Score e complicações no relógio. Além de melhorias e correções de erros."
DESCRIPTION = "Você registra a corrida. O AccliMate diz o que ela fez com você.\n\nO AccliMate transforma os treinos que já estão no app Saúde nas métricas avançadas pelas quais os corredores sérios treinam: aclimatação ao calor, aclimatação à altitude, um Hill Score para as suas subidas e previsões de prova ajustadas às condições que você realmente vai enfrentar. Não há nada para registrar e nenhuma conta para criar.\n\nACLIMATAÇÃO AO CALOR E À ALTITUDE\nDuas porcentagens, de 0 a 100, atualizadas conforme você treina. A pontuação do calor segue sua progressão em estágios, à medida que a adaptação se constrói ao longo de uma a duas semanas de treino em clima quente — e diminui quando o treino para. A pontuação da altitude contabiliza a dose do jeito que a altitude realmente funciona: as horas que você vive lá em cima contam, não só os treinos, e a adaptação que você já conquistou antes volta mais rápido na segunda vez.\n\nHILL SCORE\nUma pontuação de 0 a 100 para o seu desempenho em subidas, dividida em Hill Strength, para subidas íngremes, e Hill Endurance, para as longas e graduais, construída a partir dos percursos e da frequência cardíaca das suas últimas quatro semanas de corrida. E se os seus percursos não tiverem subidas para avaliar, o AccliMate diz isso — ele nunca inventa um número.\n\nPREVISÃO DE PROVA\nEstimativas de tempo de chegada a partir do seu próprio condicionamento (baseadas em VDOT), ajustadas ao calor e à altitude do dia da prova, para que o objetivo pelo qual você treina seja aquele que as condições permitem.\n\nAS LEITURAS QUE VOCÊ CONHECE DOS RELÓGIOS TOPO DE LINHA\nPorcentagens de aclimatação ao calor, aclimatação à altitude, pontuação de subidas e previsão de prova — essas são as métricas avançadas que os corredores conhecem dos relógios topo de linha. A Garmin oferece as quatro, até um Hill Score dividido em força e resistência. A Coros pontua a aclimatação à altitude com seu Altitude Acclimation Index e prevê tempos de prova no EvoLab. A Polar detalha cada subida com o Hill Splitter e estima tempos de chegada a partir do Running Index. A Suunto acompanha a aclimatação à altitude pelo oxigênio no sangue. O AccliMate calcula essa mesma classe de leituras a partir dos treinos que já estão no seu telefone — e ajusta suas previsões de prova ao calor e à altitude do dia da prova — no iPhone e no Apple Watch que você já tem. O AccliMate é um software independente; não é feito nem endossado por Garmin, Coros, Polar ou Suunto.\n\nBASEADO EM CIÊNCIA PUBLICADA — E MOSTRA O TRABALHO\nCada modelo é pesquisa publicada (calor: Périard e colegas; altitude: Gore e colegas; custo da subida: Minetti e colegas), e cada número mostra as sessões que o geraram, as condições em que foram feitas e a citação por trás dele — abra Sources & evidence dentro do aplicativo. São estimativas, rotuladas honestamente, não medições disfarçadas de exatas.\n\nEM CASA E NO PULSO\nOs widgets mantêm as duas pontuações de aclimatação, seu Hill Score e seus tempos previstos na tela inicial. No Apple Watch, as complicações trazem as mesmas leituras, e a tela Ultra coloca cada métrica lado a lado. Seu histórico é construído a partir dos últimos 90 dias de treino na primeira configuração do aplicativo, e um novo dia é adicionado a cada dia depois disso, você abrindo o aplicativo ou não.\n\nSuas zonas de frequência cardíaca são derivadas dos seus próprios dados registrados, e você pode informar sua idade para que a estimativa de frequência cardíaca máxima tenha um piso. Distâncias, temperaturas e altitudes podem ser exibidas no sistema métrico ou imperial.\n\nEstimado a partir dos seus treinos e do clima local. Não é uma medição médica — a resposta individual ao calor varia muito."

def get(path):
    st, r = call("GET", path)
    return r

infos = get(f"/v1/apps/{APP}/appInfos?limit=10").get("data", [])
assert len(infos) == 1, f"expected exactly 1 appInfo, got {len(infos)}"
INFO = infos[0]["id"]
vers = get(f"/v1/apps/{APP}/appStoreVersions?limit=20").get("data", [])
ver = next(v for v in vers if v.get("attributes", {}).get("versionString") == "1.2")
VID = ver["id"]
print("appInfo:", INFO, "| version 1.2:", VID, ver.get("attributes", {}).get("appStoreState"))

ilocs = get(f"/v1/appInfos/{INFO}/appInfoLocalizations?limit=50").get("data", [])
pt_i = next((l for l in ilocs if l.get("attributes", {}).get("locale") == "pt-BR"), None)
vlocs = get(f"/v1/appStoreVersions/{VID}/appStoreVersionLocalizations?limit=50").get("data", [])
pt_v = next((l for l in vlocs if l.get("attributes", {}).get("locale") == "pt-BR"), None)
print("existing pt-BR: appInfo", bool(pt_i), "| version", bool(pt_v))

verdict = {}

# ---- appInfo pt-BR ---------------------------------------------------------
if pt_i:
    ILOC = pt_i["id"]
    st, r = call("PATCH", f"/v1/appInfoLocalizations/{ILOC}",
                 {"data": {"type": "appInfoLocalizations", "id": ILOC,
                           "attributes": {"name": NAME, "subtitle": SUBTITLE}}},
                 expect=(200, 409, 422))
    verdict["appInfo"] = f"patched-existing -> {st}"
else:
    st, r = call("POST", "/v1/appInfoLocalizations",
                 {"data": {"type": "appInfoLocalizations",
                           "attributes": {"locale": "pt-BR", "name": NAME,
                                          "subtitle": SUBTITLE},
                           "relationships": {"appInfo": {"data": {"type": "appInfos", "id": INFO}}}}},
                 expect=(200, 201, 409, 422))
    if st in (200, 201):
        ILOC = r["data"]["id"]
        verdict["appInfo"] = f"created {ILOC}"
    else:
        ILOC = None
        verdict["appInfo"] = f"BLOCKED {st}: " + json.dumps(r.get("errors", r), ensure_ascii=False)[:600]
print("appInfo verdict:", verdict["appInfo"])

# ---- version pt-BR ----------------------------------------------------------
ATTRS = {"description": DESCRIPTION, "keywords": KEYWORDS,
         "promotionalText": PROMO, "supportUrl": SUPPORT_URL, "whatsNew": WHATS_NEW}
if pt_v:
    VLOC = pt_v["id"]
    st, r = call("PATCH", f"/v1/appStoreVersionLocalizations/{VLOC}",
                 {"data": {"type": "appStoreVersionLocalizations", "id": VLOC,
                           "attributes": ATTRS}},
                 expect=(200, 409, 422))
    verdict["version"] = f"patched-existing -> {st}"
else:
    st, r = call("POST", "/v1/appStoreVersionLocalizations",
                 {"data": {"type": "appStoreVersionLocalizations",
                           "attributes": dict(ATTRS, locale="pt-BR"),
                           "relationships": {"appStoreVersion": {"data": {"type": "appStoreVersions", "id": VID}}}}},
                 expect=(200, 201, 409, 422))
    if st in (200, 201):
        VLOC = r["data"]["id"]
        verdict["version"] = f"created {VLOC}"
    else:
        VLOC = None
        verdict["version"] = f"BLOCKED {st}: " + json.dumps(r.get("errors", r), ensure_ascii=False)[:600]
print("version verdict:", verdict["version"])

# ---- read-back of whatever now exists ---------------------------------------
ilocs = get(f"/v1/appInfos/{INFO}/appInfoLocalizations?limit=50").get("data", [])
pt_i = next((l for l in ilocs if l.get("attributes", {}).get("locale") == "pt-BR"), None)
if pt_i:
    a = pt_i.get("attributes", {})
    for k, want in [("name", NAME), ("subtitle", SUBTITLE)]:
        assert a.get(k) == want, f"appInfo read-back MISMATCH {k}: {a.get(k)!r} != {want!r}"
        print("read-back OK: appInfo." + k)
vlocs = get(f"/v1/appStoreVersions/{VID}/appStoreVersionLocalizations?limit=50").get("data", [])
pt_v = next((l for l in vlocs if l.get("attributes", {}).get("locale") == "pt-BR"), None)
if pt_v:
    a = pt_v.get("attributes", {})
    for k, want in [("description", DESCRIPTION), ("keywords", KEYWORDS),
                    ("promotionalText", PROMO), ("supportUrl", SUPPORT_URL),
                    ("whatsNew", WHATS_NEW)]:
        assert a.get(k) == want, f"version read-back MISMATCH {k}"
        print("read-back OK: version." + k)
print("VERDICT " + json.dumps(verdict, ensure_ascii=False))
print("AC-68 APPLY V2 DONE")
