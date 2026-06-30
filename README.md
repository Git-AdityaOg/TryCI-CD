# Azure DevOps Beginner Project — Java + Maven + Docker + ACR + ARM

A minimal Spring Boot REST service used to practice the full Azure DevOps
flow: local dev -> Azure Repos -> CI build pipeline -> Docker image -> Azure
Container Registry (ACR) -> Release pipeline -> QA -> Prod, with QA/Prod
infrastructure defined as ARM templates.

## What's in this repo

```
devops-demo/
├── pom.xml                              Maven build (Spring Boot, Java 17)
├── src/main/java/...                    App code (controller + service)
├── src/test/java/...                    JUnit test, runs in CI
├── src/main/resources/application.properties
├── Dockerfile                           Multi-stage build -> small runtime image
├── azure-pipelines.yml                  CI build pipeline (YAML)
└── arm-templates/
    ├── webapp-template.json             One reusable ARM template
    └── parameters/
        ├── qa.parameters.json           QA-specific values (smaller SKU)
        └── prod.parameters.json         Prod-specific values (bigger SKU)
```

The app exposes two endpoints once running: `GET /api/hello?name=YourName`
and `GET /actuator/health` (used for Docker healthchecks and for sanity
checks after deployment).

---

## 1. Prerequisites

- An Azure subscription
- An Azure DevOps organization and a new Project (dev.azure.com)
- Locally installed: JDK 17, Maven, Docker, Git, and the Azure CLI
- (Optional but recommended) `az login` done locally so you can create ACR
  and resource groups from the CLI instead of clicking through the portal

## 2. Push this project to Azure Repos

1. In your Azure DevOps project, open **Repos** — it starts empty with a
   "clone repo" URL, something like
   `https://dev.azure.com/<org>/<project>/_git/<repo>`.
2. From inside this project folder:
   ```bash
   git init                      # only if not already a repo
   git remote add origin https://dev.azure.com/<org>/<project>/_git/<repo>
   git add .
   git commit -m "Initial commit: devops-demo skeleton"
   git push -u origin main
   ```
3. Azure Repos will prompt for credentials the first time — use a
   **Personal Access Token (PAT)** (User Settings -> Personal Access
   Tokens -> New Token, scope: Code Read & Write) as the password.

This is your practice repo — branch off it, make a small code change (e.g.
edit the greeting text), commit, and push again later to see the pipeline
re-trigger automatically.

## 3. Create the Azure Container Registry (ACR)

```bash
az group create --name devops-demo-rg --location eastus
az acr create --resource-group devops-demo-rg \
  --name <your-acr-name> --sku Basic --admin-enabled true
```

Enabling the admin account is the simplest way to authenticate for a
beginner project (username/password). For production use you'd switch to a
managed identity or service principal instead.

## 4. Create resource groups for QA and Prod

```bash
az group create --name devops-demo-qa-rg  --location eastus
az group create --name devops-demo-prod-rg --location eastus
```

Keeping QA and Prod in separate resource groups makes it easy to apply
different access controls and to tear down QA without touching Prod.

## 5. Create service connections in Azure DevOps

Go to **Project Settings -> Service connections -> New service connection**:

- **Docker Registry** connection, type "Azure Container Registry", pointing
  at the ACR you created. Name it `acr-service-connection` (matches the
  variable in `azure-pipelines.yml`), or change the variable to match
  whatever name you choose.
- **Azure Resource Manager** connection (service principal, automatic) with
  access to your subscription/resource groups. Name it something like
  `azure-arm-connection` — you'll reference this in the release pipeline.

## 6. Create the CI build pipeline

1. **Pipelines -> New Pipeline -> Azure Repos Git -> select this repo ->
   Existing Azure Pipelines YAML file -> `/azure-pipelines.yml`**.
2. Save and run. The pipeline does three things in order:
   - **Build**: `mvn clean test package` — compiles the app and runs the
     JUnit test, publishing results so failures show up in the pipeline UI.
   - **DockerBuildPush**: builds the Docker image using the multi-stage
     `Dockerfile` and pushes it to ACR, tagged with both the build number
     and `latest`.
   - **PublishArtifacts**: publishes the `arm-templates/` folder as a
     pipeline artifact named `arm-templates` — this is what the release
     pipeline will consume.
3. After a successful run, check **ACR -> Repositories** in the Azure
   portal — you should see the `devops-demo` repository with your new tag.

## 7. Create Environments with an approval gate on Prod

**Pipelines -> Environments -> New environment**, create two: `QA` and
`Production`. On `Production`, add an **Approval check** (Approvals and
checks -> Approvals) naming yourself or a teammate as approver. This is
what forces a manual sign-off before anything reaches Prod.

## 8. Create the Release pipeline

**Pipelines -> Releases -> New release pipeline** (classic UI):

1. **Artifacts**: add the build pipeline as the artifact source (it will
   pull the `arm-templates` artifact published in step 6).
2. **Stage 1 — QA**:
   - Link it to the `QA` environment.
   - Add an **"ARM Template Deployment"** task:
     - Azure Resource Manager connection: `azure-arm-connection`
     - Resource group: `devops-demo-qa-rg`
     - Template location: point to
       `$(System.DefaultWorkingDirectory)/_<build-pipeline-name>/arm-templates/webapp-template.json`
     - Template parameters: the `qa.parameters.json` file from the same
       artifact path.
     - Override the `imageTag` parameter with `$(Build.BuildId)` (or
       whichever build number variable is available) so QA always deploys
       the image that was just built — and override `acrUsername` /
       `acrPassword` from a **variable group** (Pipelines -> Library) you
       create with your ACR admin credentials, marked as secret.
3. **Stage 2 — Prod**: clone Stage 1, but point it at the `Production`
   environment, resource group `devops-demo-prod-rg`, and
   `prod.parameters.json`. Because `Production` has an approval check, this
   stage will pause and wait for sign-off before it runs.
4. Set the release pipeline to trigger automatically whenever a new build
   artifact is available (Continuous deployment trigger on the artifact).

## 9. Run it end to end

1. Push a commit to `main` -> CI build pipeline runs automatically ->
   image pushed to ACR -> `arm-templates` artifact published.
2. Release pipeline triggers -> QA stage deploys automatically -> hit
   `https://devops-demo-qa.azurewebsites.net/api/hello?name=YourName` to
   confirm it's live.
3. Go to the release in Azure DevOps, approve the Prod stage -> Prod
   deploys -> verify
   `https://devops-demo-prod.azurewebsites.net/api/hello`.

---

## The workflow, in one sentence each

1. **Dev**: write/change code locally, run `mvn test` to sanity-check.
2. **Push**: commit and `git push` to Azure Repos.
3. **CI trigger**: the push to `main` automatically starts the build
   pipeline.
4. **Build & test**: Maven compiles the app and runs unit tests; the
   pipeline fails fast here if a test breaks.
5. **Containerize**: Docker builds an image from the multi-stage
   `Dockerfile` (build stage compiles the jar, runtime stage is a slim JRE
   image).
6. **Push to ACR**: the image is tagged with the build number and pushed
   to your private Azure Container Registry.
7. **Publish IaC**: the ARM templates that describe QA/Prod infrastructure
   are published as a pipeline artifact.
8. **Release to QA**: the release pipeline deploys the ARM template (with
   QA parameters) to the QA resource group, pointing the Web App at the
   image tag that was just built.
9. **Verify in QA**: manual or automated checks against the QA URL.
10. **Approval gate**: a human approves promotion to Production.
11. **Release to Prod**: the same ARM template, now with Prod parameters
    (bigger SKU, separate app), deploys the identical image to Production.

The key idea worth internalizing: **the same Docker image** built once in
CI is promoted unchanged through QA and Prod — only the *infrastructure
parameters* differ between environments, never the artifact itself. That's
what makes the deployment trustworthy.

## Next steps once this feels comfortable

- Convert the classic Release pipeline into a multi-stage YAML pipeline
  using `environments:` blocks, so the whole CI/CD flow lives in one
  versioned file.
- Replace the ACR admin username/password with a managed identity.
- Add a SonarQube or Trivy (image scanning) step between build and push.
