"""Exercise the HTTP routes against the ephemeral lab. Never log session material."""
import json
import sys
import httpx
from fastapi.testclient import TestClient
from investigator import Sources, create_app

def main():
    args = json.load(sys.stdin)
    grafana = args["grafana"]
    proxy = grafana + "/api/datasources/proxy/uid/"
    with httpx.Client(timeout=5, trust_env=False) as client:
        def authenticate(request):
            if str(request.url).startswith(proxy):
                request.headers["Cookie"] = args["cookie"]
        client.event_hooks["request"].append(authenticate)
        source = Sources(client, args["detector"], proxy + "chaosmind-prom",
                         proxy + "loki", proxy + "tempo")
        with TestClient(create_app(source)) as api:
            response = api.post("/investigations/" + args["incident"],
                                json={"trace_id": args["trace"]})
            response.raise_for_status()
            print(json.dumps(response.json()))

if __name__ == "__main__":
    main()
