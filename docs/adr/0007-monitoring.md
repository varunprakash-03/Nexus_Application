# 0007 · Distinguish a failed probe from lost monitoring

Prometheus scrapes the detector every five seconds with a three-second timeout. Grafana queries Prometheus through a provisioned data source. Both run in a separate Compose project, bind their published ports to loopback, and retain local volumes. The dashboard JSON is the source of truth.

The detector exports a state value for each target. Values 0 through 4 mean unknown, healthy, degraded, unavailable and recovering respectively. The timestamp records when the last check completed. Dashboard queries require a successful scrape and a sample less than 20 seconds old. A scrape failure or stalled probe should leave a gap. Treat an outage of Prometheus itself as a data source problem.

The latency graph divides the per-second increase of total probe duration by probe frequency. The failure graph counts unreachable, HTTP server errors and explicit down signals as a fraction of all probe observations. Neither graph describes employee request latency or traffic. A backup login check does not measure file availability.

The local stack shares the same host and Docker engine. No external alert delivery or automated remediation is configured.

## Interview practice

- Why can a fresh scrape contain stale service information?
- What information is lost if missing samples become zeros?
