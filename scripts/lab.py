"""Run against an isolated Floci instance with no other lab consumers."""
import json
import os
from pathlib import Path
import re
import subprocess
import time
from urllib.error import HTTPError
from urllib.request import Request, urlopen
from uuid import uuid4

run = uuid4().hex[:10]
logs = Path(".lab") / run
logs.mkdir(parents=True)
print("Logs:", logs, flush=True)
processes = {}
normal, crash = "ok-" + run, "fail-" + run


def start(name, **options):
    with (logs / name).open("a") as output:
        processes[name] = subprocess.Popen(
            ["java", "-jar", f"{name}/target/{name}-1.jar"],
            stdout=output, stderr=subprocess.STDOUT,
            env={**os.environ, "PAUSE_REWARD": "", **options})


def wait(condition, label, seconds=30):
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        for name, process in processes.items():
            if process.poll() is not None:
                raise RuntimeError(f"See {logs / name}")
        if condition():
            return
        time.sleep(.15)
    raise TimeoutError(label)


def hero_log():
    return (logs / "hero").read_text()


def api(path, data=None):
    req = Request("http://127.0.0.1:808" + path,
                  json.dumps(data).encode() if data else None,
                  {"Content-Type": "application/json"})
    with urlopen(req, timeout=5) as response:
        return json.load(response)


def reward(key, hero=None):
    data = dict(heroId=hero, xp=100, item="potion") if hero else None
    return api("0/rewards/" + key, data)["state"]


def verify(key, state, count):
    actual = (reward(key), api("1/heroes/" + key)["xp"], api("2/heroes/" + key)["potion"])
    print(key, actual, flush=True)
    if actual != (state, 100, count):
        raise AssertionError(actual)


def replay(service, queue, kind, cause=None):
    # Floci accepts unsigned local requests. Never send these to an AWS account.
    def sqs(operation, **body):
        req = Request("http://127.0.0.1:4566/", json.dumps(body).encode(),
                      {"Content-Type": "application/x-amz-json-1.0",
                       "X-Amz-Target": "AmazonSQS." + operation})
        with urlopen(req, timeout=5) as response:
            return json.load(response)

    message = uuid4().hex
    event = dict(messageId=message, rewardId=normal, schemaVersion=1, type=kind,
                 causationId=cause, occurredAt="2026-01-01T00:00:00Z",
                 payload=dict(heroId=normal, xp=100, item="potion"))
    url = sqs("GetQueueUrl", QueueName=queue)["QueueUrl"]
    sqs("SendMessage", QueueUrl=url, MessageBody=json.dumps(event))
    suffix = f" type={kind} rewardId={normal} messageId={message}"
    wait(lambda: "ACK" + suffix in (logs / service).read_text(), kind)
    if "DUPLICATE" + suffix not in (logs / service).read_text():
        raise AssertionError(kind)


def published(kind):
    prefix = f"PUBLISHED type={kind} rewardId={normal} messageId="
    lines = (logs / "quest").read_text()
    if lines.count(prefix) != 1:
        raise AssertionError(kind)
    return lines.split(prefix)[1].split()[0]


try:
    start("hero", PAUSE_REWARD=crash)
    start("inventory")
    start("quest")
    wait(lambda: all("Started " + n.title() in (logs / n).read_text()
                     for n in processes), "startup", 60)
    reward(normal, normal)
    wait(lambda: reward(normal) == "COMPLETED", "happy path")
    reward(normal, normal)
    try:
        reward(normal, "other")
    except HTTPError as error:
        if error.code != 409:
            raise
    else:
        raise AssertionError("Expected conflict")
    replay("hero", "hero-commands", "GrantExperience")
    replay("inventory", "inventory-commands", "DeliverItem", "retry")
    replay("quest", "quest-results", "ExperienceGranted", published("GrantExperience"))
    published("DeliverItem")
    verify(normal, "COMPLETED", 1)

    reward(crash, crash)
    marker = " type=GrantExperience rewardId=" + crash + " messageId="
    barrier = "BUSINESS_COMMITTED_BEFORE_RESULT_PUBLICATION" + marker
    wait(lambda: barrier in hero_log(), "barrier")
    message = hero_log().split(barrier)[1].split()[0]
    processes["hero"].kill()
    processes["hero"].wait()
    start("hero")
    suffix = marker + message
    wait(lambda: "ACK" + suffix in hero_log(), "inconclusive: no ACK after restart", 60)
    log = hero_log()
    if log.count("COMMIT" + suffix) != 1 or "DUPLICATE" + suffix not in log:
        raise AssertionError("Missing duplicate evidence")
    if len(re.findall("RECEIVED .*" + suffix, log)) < 2:
        raise AssertionError("Inconclusive: redelivery not observed")
    if "PUBLISHED type=ExperienceGranted rewardId=" + crash in log:
        raise AssertionError("Unexpected publication")
    verify(crash, "XP_PENDING", 0)
finally:
    for process in processes.values():
        process.terminate()
    for process in processes.values():
        try:
            process.wait(timeout=5)
        except subprocess.TimeoutExpired:
            process.kill()
            process.wait()
