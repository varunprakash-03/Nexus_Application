# 0007 · Distinguish a failed probe from lost monitoring

Prometheus scrapes the detector every five seconds with a three-second timeout. Grafana queries Prometheus through a provisioned data source. Both run in a separate Compose project, bind their published ports to loopback, and retain local volumes. The dashboard JSON is the source of truth.

The detector exports a state value for each target. Values 0 through 4 mean unknown, healthy, degraded, unavailable and recovering respectively. The timestamp records when the last check completed. Dashboard queries require a successful scrape and a sample less than 20 seconds old. A scrape failure or stalled probe should leave a gap. Treat an outage of Prometheus itself as a data source problem.

The latency graph divides the per-second increase of total probe duration by probe frequency. The failure graph counts unreachable, HTTP server errors and explicit down signals as a fraction of all probe observations. Neither graph describes employee request latency or traffic. A backup login check does not measure file availability.

The local stack shares the same host and Docker engine. No external alert delivery or automated remediation is configured.

## Detector outage exercise

The disposable lab scrapes every two seconds. The Monitoring scenario verifies a successful scrape and all three healthy states before stopping only the detector. Prometheus continues running. It must report one failed scrape target (`up=0`) and an empty instant vector for probe states. A failed Prometheus request cannot satisfy these checks. The browser checks the current status cards separately because historical graphs can still show earlier observations.

During the gap the test checks Nexus health and bucket access directly and compares the exact shared fixture bytes downloaded from both services. These checks sample availability at that moment. They cannot establish continuous availability throughout the gap. On restart the detector loses its in-memory incident history. An empty incident list after recovery only describes the new process.

The measured intervals start before each Docker command and end after the corresponding dashboard screenshot. They include Docker control time, polling, scrape and dashboard refresh delays.

## Interview practice

- Why can a fresh scrape contain stale service information?
- What information is lost if missing samples become zeros?
- How would you detect a Prometheus outage if the same Prometheus instance evaluates all alerts?
