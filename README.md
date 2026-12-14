# Java Calculator with GUI

A Java Swing desktop calculator used as a DevOps case study. It demonstrates
the full lifecycle (Plan, Code, Build, Test, Release, Deploy, Operate, Monitor)
with Git/GitHub, Maven, JUnit, Jenkins and Docker.

## What it does

A simple calculator with a Swing graphical interface for addition, subtraction,
multiplication and division. The arithmetic lives in a separate
`CalculatorEngine` class so it can be unit tested on its own, and the same jar
can also run in a headless (text) mode so it works inside a Docker container.

## Tech stack

- **Java 17**, **Swing** for the GUI
- **Maven** build; **JUnit 5** tests
- **Docker** multi-stage build
- **Jenkins** declarative pipeline (`Jenkinsfile`)

## Project layout

```text
src/main/java/cal/Calculator.java        Swing GUI (dispatches to CLI when headless)
src/main/java/cal/CalculatorEngine.java  Pure arithmetic (unit tested)
src/main/java/cal/CalculatorCli.java     Headless / command-line mode
src/test/java/cal/CalculatorEngineTest.java  JUnit 5 tests
pom.xml                                  Maven build
Dockerfile                               Multi-stage build + headless runtime
Jenkinsfile                              CI/CD pipeline
```

## Build and test

```bash
mvn clean verify
```

This compiles the code, runs the JUnit tests and packages `target/calculator.jar`.

## Run it

Graphical mode (on a desktop with a display):

```bash
java -jar target/calculator.jar
```

Headless / command-line mode (one calculation, then exit):

```bash
java -jar target/calculator.jar 6 / 3      # prints 6.0 / 3.0 = 2.0
```

Interactive mode (stays open for repeated calculations):

```bash
java -jar target/calculator.jar --interactive
```

## Keep the calculator running in Docker

Build the image and start an interactive container. Docker Desktop will show it
as running while the calculator waits for input:

```bash
docker build -t java-calculator-with-gui .
docker run -it --name java-calculator-with-gui java-calculator-with-gui --interactive
```

Enter calculations such as `6 / 3`; type `exit` to stop the container. To start
it in the background and attach later:

```bash
docker run -d -it --name java-calculator-with-gui java-calculator-with-gui --interactive
docker attach java-calculator-with-gui
```

Use `Ctrl+P`, then `Ctrl+Q` to detach without stopping it. Stop it with
`docker stop java-calculator-with-gui`.

## Run one-off Docker commands

The GUI cannot draw inside a container, so the image runs the calculator in its
headless mode.

```bash
docker build -t java-calculator-with-gui .
docker run --rm java-calculator-with-gui            # runs a short demo
docker run --rm java-calculator-with-gui 6 / 3      # does one calculation
```

## Run the calculator API on Kubernetes

The calculator can also run as a small HTTP API. The Kubernetes Deployment starts
the existing Docker image with `--server`; the Swing GUI and command-line modes
remain available as before. The API listens on port 8080 and provides:

- `GET /health`
- `GET /calculate?a=6&op=%2B&b=3` (encode `+` as `%2B`)

Build and publish the image to the repository used in
`kubernetes/deployment.yaml`. The Jenkins pipeline can do this on push, or run:

```powershell
mvn -B clean package
docker build -t calum1/java-calculator-with-gui:latest .
docker push calum1/java-calculator-with-gui:latest
```

For a local Docker Desktop cluster, first verify the selected context, then apply
the Kubernetes resources:

```powershell
kubectl config current-context
kubectl get nodes
kubectl apply -f kubernetes/
kubectl rollout status deployment/calculator-api --timeout=180s
kubectl get deployments,pods,services
```

Forward the Service to localhost (leave this command running):

```powershell
kubectl port-forward service/calculator-service 8080:8080
```

In another PowerShell window, test the API:

```powershell
Invoke-RestMethod "http://localhost:8080/health"
Invoke-RestMethod "http://localhost:8080/calculate?a=6&op=%2B&b=3"
```

Scale the API and inspect the Pods:

```powershell
kubectl scale deployment/calculator-api --replicas=4
kubectl rollout status deployment/calculator-api --timeout=180s
kubectl get pods -l app=calculator-api -o wide
```

The Service keeps the same address while Kubernetes replaces or scales Pods.
The NodePort Service is also available for cluster-node access, but port
forwarding is the reliable local-development path. Use only a cluster you are
authorized to manage.

## Monitor Kubernetes with Grafana

Install Helm, then add the Prometheus community chart repository:

```powershell
helm repo add prometheus-community https://prometheus-community.github.io/helm-charts
helm repo update
```

Install Prometheus, Grafana, and Kubernetes metrics exporters into the local
cluster:

```powershell
helm upgrade --install monitoring prometheus-community/kube-prometheus-stack `
  --namespace monitoring `
  --create-namespace `
  --values .\kubernetes\monitoring-values.yaml `
  --wait --timeout 10m
kubectl get pods -n monitoring
```

The local values disable Alertmanager and the optional Prometheus Operator
admission webhook. They also pin Grafana to a standard image tag because the
Docker Desktop cluster had image-pull failures with the chart's default
distroless image. This is a local learning setup, not a production security
configuration.

Retrieve the generated Grafana password in PowerShell (username: `admin`):

```powershell
$encoded = kubectl get secret monitoring-grafana -n monitoring -o jsonpath="{.data.admin-password}"
[Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($encoded))
```

Forward Grafana to localhost, keeping this command running:

```powershell
kubectl port-forward -n monitoring service/monitoring-grafana 3001:80
```

Open `http://localhost:3001`, sign in, and use the preloaded Kubernetes
dashboards to inspect cluster and Pod health/resource metrics. The calculator
is monitored as a Kubernetes workload; this setup does not collect
calculator-specific request or latency metrics.

To add the custom calculator dashboard, select **Dashboards → New → Import**,
upload `kubernetes/calculator-dashboard.json`, and select the Prometheus data
source if prompted. The dashboard shows calculator Pod CPU and memory usage,
the number of ready calculator Pods, restarts, response rate by HTTP status,
and HTTP errors during the last hour. Use the `default` namespace and a recent
time range to view the running workload.

### Calculator API metrics and alerts

The API exposes Prometheus counters at `/metrics` for HTTP responses and error
responses, grouped by status code. The `ServiceMonitor` scrapes these metrics;
the `PrometheusRule` adds alerts when calculator replicas are unavailable or
the API returns HTTP errors. After installing or upgrading the monitoring
chart, apply the monitor and alert rules:

```powershell
helm upgrade --install monitoring prometheus-community/kube-prometheus-stack `
  --namespace monitoring `
  --create-namespace `
  --values .\kubernetes\monitoring-values.yaml `
  --wait --timeout 10m
kubectl apply -f .\kubernetes\calculator-monitoring.yaml
```

Rebuild and deploy the calculator image containing `/metrics` before expecting
application metrics. To test error tracking, send a division-by-zero request;
it returns HTTP 422 and increments the error counter. The error alert can then
be viewed in Grafana's **Alerting → Alert rules** after Prometheus evaluates
the rule. These rules display alerts in the monitoring UI; external
notifications are not configured.

## CI pipeline (Jenkins)

The `Jenkinsfile` defines these stages: Checkout -> Build -> Unit Tests ->
Package -> Docker Build -> Deploy (headless run). Point a Jenkins job at this
repo and configure Maven (`Maven-3.9`) and JDK (`JDK-17`) in the Jenkins global
tools. A GitHub webhook (or a pollSCM/cron trigger) starts the build on each
push.

## Screenshots

### Jenkins Pipeline

![Pipeline](img/jenkins-pipeline.png)

### Successful Build

![Successful Build](img/build-success.png)

## Author

Calum Price
