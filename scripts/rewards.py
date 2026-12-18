"""Cliente HTTP del laboratorio. Los contadores pertenecen al héroe completo."""
import json
import re
import sys
import time
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen


def request(port, path, data=None):
    req = Request(f"http://127.0.0.1:{port}/{path}",
                  json.dumps(data).encode() if data else None,
                  {"Content-Type": "application/json"})
    with urlopen(req, timeout=4) as response:
        return json.load(response)


def show(hero, reward):
    result = request(8080, "rewards/" + reward)
    if result["payload"]["heroId"] != hero:
        raise SystemExit("La recompensa pertenece a otro héroe")
    print(f"{reward} | {hero} | Quest {result['state']}", end="", flush=True)
    for port, field in [(8081, "xp"), (8082, "potion")]:
        try:
            value = request(port, "heroes/" + hero)[field]
        except (URLError, OSError):
            value = "sin conexión"
        print(f" | {field} {value}", end="")
    print(flush=True)


def main(action, hero, reward):
    if not all(re.fullmatch(r"[a-zA-Z0-9_-]{1,100}", key) for key in [hero, reward]):
        raise SystemExit("Usa identificadores de 1 a 100 letras ASCII, números, guiones o guiones bajos")
    if action == "reward":
        print(request(8080, "rewards/" + reward, dict(heroId=hero, xp=100, item="potion")))
        return
    while True:
        show(hero, reward)
        if action != "watch":
            return
        time.sleep(2)


if __name__ == "__main__":
    try:
        main(*sys.argv[1:])
    except HTTPError as error:
        sys.exit(f"HTTP {error.code} {error.reason}")
    except (URLError, OSError) as error:
        sys.exit(f"Comprueba Quest con task status. {error}")
    except KeyboardInterrupt:
        pass
