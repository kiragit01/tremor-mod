"""Uploads this version's jars to CurseForge, after showing what goes there and a "yes" (taken from Hollow Chests; the
owner, 2026-12-28: «ты можешь взять пример с проекта chest3d ... и будем публиковать так»).

python tools/publish.py          what is not there yet of the version in gradle.properties
python tools/publish.py --check  only shows it

The text is docs/release/changelog-<version>-en.md. The jars are taken from .claude/handoff/builds, the ones the owner
has played. The token and the project's number are asked for once and kept in ~/.tremor-curseforge.json, out of the
repository. What has been uploaded is noted in tools/published.json.
"""
import getpass, json, os, re, sys, urllib.error, urllib.request, uuid, zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SETTINGS = Path.home() / ".tremor-curseforge.json"
OTHER = Path.home() / ".hollowchests-curseforge.json"  # the same author's token does for all his mods
DONE = ROOT / "tools" / "published.json"
JARS = Path(os.environ.get("TREMOR_JARS", ROOT / ".claude" / "handoff" / "builds"))
SITE = os.environ.get("CURSEFORGE_SITE", "https://minecraft.curseforge.com")  # another one for the test of this script

# game version, loader, Java, release type
BUILDS = [("1.21.1", "NeoForge", 21, "release"), ("1.20.1", "Forge", 17, "release")]

# What a scanner takes for a virus: 2.5.0 for NeoForge hung under manual review with a test class that starts PowerShell.
ALIEN = re.compile(rb"java/lang/ProcessBuilder|java/net/(URL|HttpURLConnection|Socket|URLClassLoader)\b|java/net/http/|java/awt/Robot"
                   rb"|defineClass|(?i:powershell|cmd\.exe|ffmpeg)")


def version():
    return re.search(r"^mod_version=(.+)$", (ROOT / "gradle.properties").read_text(encoding="utf-8"), re.M).group(1).strip()


def changelog(v):
    path = ROOT / "docs" / "release" / f"changelog-{v}-en.md"
    if not path.exists():
        sys.exit(f"Нет {path}.")
    return re.sub(r"\A# .*\n+", "", path.read_text(encoding="utf-8")).strip()  # its title is the file's own name


def jar_of(build, v):
    return JARS / f"tremor-{build[1].lower()}-{build[0]}-{v}.jar"


def wrong(jar, v):
    """Why the jar must not go up, or None."""
    with zipfile.ZipFile(jar) as z:
        names = z.namelist()
        for name in ("META-INF/neoforge.mods.toml", "META-INF/mods.toml"):
            if name in names:
                inner = re.search(r'^\s*version\s*=\s*"([^"]+)"', z.read(name).decode("utf-8"), re.M).group(1)
                if inner != v:
                    return f"внутри версия {inner}, а не {v}: собери заново"
        alien = [n for n in names if n.endswith(".class") and ("/dev/AutoTest" in n or ALIEN.search(z.read(n)))]
        if alien:
            return f"внутри то, что проверка примет за вирус: {', '.join(alien[:3])}. Собери заново без этого"


def get(path, token):
    request = urllib.request.Request(f"{SITE}/api/game/{path}", headers={"X-Api-Token": token, "User-Agent": "upload-script"})
    with urllib.request.urlopen(request, timeout=60) as answer:
        return json.load(answer)


def versions(token):
    """CurseForge's own names of game versions, loaders, Java and sides, by their numbers: those of Minecraft's kinds only
    (one name is there more than once, of other games or plugins too: the wrong one is refused)."""
    kinds = {t["id"] for t in get("version-types", token)
             if t["slug"].startswith("minecraft") or t["slug"] in ("modloader", "java", "environment")}
    return [v for v in get("versions", token) if v["gameVersionTypeID"] in kinds]


def version_ids(build, known):
    """The numbers of a build's game version, loader, Java and sides; an unknown game version or loader stops it all."""
    game, loader, java, _ = build
    ids = []
    for name, needed in ((game, True), (loader, True), (f"Java {java}", False), ("Client", False), ("Server", False)):
        found = [k["id"] for k in known if k["name"].lower() == name.lower()]
        if found:
            ids.append(found[0])
        elif needed:
            sys.exit(f"  CurseForge не знает «{name}».")
        else:
            print(f"  (CurseForge не знает «{name}», без неё)")
    return ids


def metadata(build, v, text, ids):
    return {"changelog": text, "changelogType": "markdown", "displayName": f"Tremor {v} ({build[1]} {build[0]})",
            "releaseType": build[3], "gameVersions": ids}


def upload(jar, m, token, project):
    edge = uuid.uuid4().hex
    body = (f'--{edge}\r\nContent-Disposition: form-data; name="metadata"\r\nContent-Type: application/json\r\n\r\n{json.dumps(m)}\r\n'
            f'--{edge}\r\nContent-Disposition: form-data; name="file"; filename="{jar.name}"\r\nContent-Type: application/java-archive\r\n\r\n').encode()
    request = urllib.request.Request(f"{SITE}/api/projects/{project}/upload-file", body + jar.read_bytes() + f"\r\n--{edge}--\r\n".encode(),
                                     {"X-Api-Token": token, "Content-Type": f"multipart/form-data; boundary={edge}", "User-Agent": "upload-script"})
    with urllib.request.urlopen(request, timeout=300) as answer:
        return json.load(answer)["id"]


def token_shape(token):
    """A CurseForge token is letters, digits and dashes (36 of them). Ctrl+V into a hidden prompt on Windows gives a control
    character instead of what was copied."""
    return re.fullmatch(r"[0-9A-Za-z-]{20,}", token) is not None


def settings():
    if SETTINGS.exists():
        s = json.loads(SETTINGS.read_text(encoding="utf-8"))
        if s.get("project", "").isdigit() and token_shape(s.get("token", "")):
            return s
        SETTINGS.unlink()
    print("Первый запуск. Номер проекта (Project ID) справа на странице мода Tremor.")
    s = {"project": input("Project ID: ").strip()}
    if not s["project"].isdigit():
        sys.exit("Нужен номер проекта цифрами.")
    if OTHER.exists() and input("Взять тот же токен, что у Hollow Chests? (да/нет): ").strip().lower() in ("да", "yes", "y"):
        s["token"] = json.loads(OTHER.read_text(encoding="utf-8")).get("token", "")
    else:
        print("Токен: https://authors.curseforge.com/#/settings/api-tokens. В PowerShell вставляй правой кнопкой мыши.")
        s["token"] = getpass.getpass("Токен (при вводе не виден): ").strip()
    if not token_shape(s["token"]):
        sys.exit("Это не похоже на токен. Запусти снова.")
    with os.fdopen(os.open(SETTINGS, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600), "w", encoding="utf-8") as f:  # its owner's alone
        json.dump(s, f)
    return s


def main():
    v = version()
    text = changelog(v)
    done = json.loads(DONE.read_text(encoding="utf-8")) if DONE.exists() else {}
    todo = []
    print(f"\nTremor {v}\n")
    for build in BUILDS:
        jar = jar_of(build, v)
        if jar.name in done:
            print(f"  уже на CurseForge  {jar.name}")
        elif not jar.exists():
            sys.exit(f"  Нет {jar}.")
        elif wrong(jar, v):
            sys.exit(f"  {jar.name}: {wrong(jar, v)}.")
        else:
            print(f"  {len(todo) + 1}. загрузить  {jar.name}  ({build[1]} {build[0]}, Java {build[2]}, {build[3]})")
            todo.append((build, jar))
    print(f"\n{text}\n")
    if not todo or "--check" in sys.argv:
        return
    s = settings()
    answer = input("Опубликовать? «да» — все, номера через пробел — только эти: ").strip().lower()
    if re.fullmatch(r"[\d ]+", answer):
        todo = [x for i, x in enumerate(todo, 1) if str(i) in answer.split()]
    elif answer not in ("да", "yes", "y"):
        todo = []
    if not todo:
        sys.exit("Ничего не загружено.")
    try:
        known = versions(s["token"])
        ids = {jar.name: version_ids(build, known) for build, jar in todo}  # all checked first: nothing goes up if one is wrong
        for build, jar in todo:
            done[jar.name] = upload(jar, metadata(build, v, text, ids[jar.name]), s["token"], s["project"])
            DONE.write_text(json.dumps(done, indent=2) + "\n", encoding="utf-8")  # after each: a second run goes on from here
            print(f"  загружен  {jar.name}  (файл {done[jar.name]})")
    except urllib.error.HTTPError as e:
        sys.exit(f"  CurseForge ответил {e.code} {e.reason}: {e.read().decode('utf-8', 'replace')[:1000] or '(без текста)'}\n"
                 f"  Если дело в токене или номере проекта, удали {SETTINGS} и запусти снова.")


if __name__ == "__main__":
    main()
