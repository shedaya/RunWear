"""AC-68 apply (Dec 6, 2026): create the pt-BR localizations for
AccliMate (6828337210) on the live appInfo and on live version 1.2, then
byte-exact read-back. The S5 pack never contained AccliMate translations
(produced Dec 6, 2026 - see listings/acclimate/pt-BR/listing.json in the
S5 tree, the single source of these strings). Metadata-only: no build,
no version change, nothing submitted. Idempotent: if a pt-BR localization
already exists it is PATCHed to the same values instead of re-created."""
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

# ---- 1. Resolve live appInfo + version 1.2 --------------------------------
infos = get(f"/v1/apps/{APP}/appInfos?limit=10").get("data", [])
assert len(infos) == 1, f"expected exactly 1 appInfo, got {len(infos)}"
INFO = infos[0]["id"]
print("appInfo:", INFO, infos[0].get("attributes", {}).get("appStoreState"))

vers = get(f"/v1/apps/{APP}/appStoreVersions?limit=20").get("data", [])
ver = next(v for v in vers if v.get("attributes", {}).get("versionString") == "1.2")
VID = ver["id"]
vstate = ver.get("attributes", {}).get("appStoreState")
print("version 1.2:", VID, vstate)
assert vstate == "READY_FOR_SALE", f"version 1.2 not live: {vstate}"

ilocs = get(f"/v1/appInfos/{INFO}/appInfoLocalizations?limit=50").get("data", [])
en_i = next(l for l in ilocs if l.get("attributes", {}).get("locale") == "en-US")
assert en_i.get("attributes", {}).get("name") == "AccliMate: Running Metrics"
pt_i = next((l for l in ilocs if l.get("attributes", {}).get("locale") == "pt-BR"), None)

vlocs = get(f"/v1/appStoreVersions/{VID}/appStoreVersionLocalizations?limit=50").get("data", [])
en_v = next(l for l in vlocs if l.get("attributes", {}).get("locale") == "en-US")
pt_v = next((l for l in vlocs if l.get("attributes", {}).get("locale") == "pt-BR"), None)
print("existing pt-BR: appInfo", bool(pt_i), "| version", bool(pt_v))

# ---- 2. Create or update the pt-BR appInfo localization -------------------
if pt_i:
    ILOC = pt_i["id"]
    call("PATCH", f"/v1/appInfoLocalizations/{ILOC}",
         {"data": {"type": "appInfoLocalizations", "id": ILOC,
                   "attributes": {"name": NAME, "subtitle": SUBTITLE}}})
    print("appInfo pt-BR PATCHed:", ILOC)
else:
    st, r = call("POST", "/v1/appInfoLocalizations",
                 {"data": {"type": "appInfoLocalizations",
                           "attributes": {"locale": "pt-BR", "name": NAME,
                                          "subtitle": SUBTITLE},
                           "relationships": {"appInfo": {"data": {"type": "appInfos", "id": INFO}}}}},
                 expect=(200, 201))
    ILOC = r["data"]["id"]
    print("appInfo pt-BR CREATED:", ILOC)

# ---- 3. Create or update the pt-BR version localization -------------------
ATTRS = {"description": DESCRIPTION, "keywords": KEYWORDS,
         "promotionalText": PROMO, "supportUrl": SUPPORT_URL, "whatsNew": WHATS_NEW}
if pt_v:
    VLOC = pt_v["id"]
    call("PATCH", f"/v1/appStoreVersionLocalizations/{VLOC}",
         {"data": {"type": "appStoreVersionLocalizations", "id": VLOC,
                   "attributes": ATTRS}})
    print("version pt-BR PATCHed:", VLOC)
else:
    st, r = call("POST", "/v1/appStoreVersionLocalizations",
                 {"data": {"type": "appStoreVersionLocalizations",
                           "attributes": dict(ATTRS, locale="pt-BR"),
                           "relationships": {"appStoreVersion": {"data": {"type": "appStoreVersions", "id": VID}}}}},
                 expect=(200, 201))
    VLOC = r["data"]["id"]
    print("version pt-BR CREATED:", VLOC)

# ---- 4. Byte-exact read-back ----------------------------------------------
ri = get(f"/v1/appInfoLocalizations/{ILOC}").get("data", {}).get("attributes", {})
rv = get(f"/v1/appStoreVersionLocalizations/{VLOC}").get("data", {}).get("attributes", {})
checks = {
    "appInfo.locale": (ri.get("locale"), "pt-BR"),
    "appInfo.name": (ri.get("name"), NAME),
    "appInfo.subtitle": (ri.get("subtitle"), SUBTITLE),
    "version.locale": (rv.get("locale"), "pt-BR"),
    "version.description": (rv.get("description"), DESCRIPTION),
    "version.keywords": (rv.get("keywords"), KEYWORDS),
    "version.promotionalText": (rv.get("promotionalText"), PROMO),
    "version.supportUrl": (rv.get("supportUrl"), SUPPORT_URL),
    "version.whatsNew": (rv.get("whatsNew"), WHATS_NEW),
}
for k, (got, want) in checks.items():
    assert got == want, f"READ-BACK MISMATCH on {k}:\n got={got!r}\nwant={want!r}"
    print("read-back OK:", k)

# en-US must be untouched
ri2 = get(f"/v1/appInfoLocalizations/{en_i['id']}").get("data", {}).get("attributes", {})
rv2 = get(f"/v1/appStoreVersionLocalizations/{en_v['id']}").get("data", {}).get("attributes", {})
assert ri2.get("name") == "AccliMate: Running Metrics" and ri2.get("subtitle") == "Race, Heat, Hill, & Altitude"
assert rv2.get("keywords") == "hill score,heat training,altitude,race predictor,VDOT,marathon,trail running,endurance,climb,weather"
print("en-US untouched OK")
print(json.dumps({"appInfoLocId": ILOC, "versionLocId": VLOC}))
print("AC-68 APPLY DONE")
