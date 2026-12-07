# AWS CodeBuild + ECR: MTMS E2E Automation

Runs a TestNG suite of this repository (`com.tolaram:mtms-e2e-test`, Java 21, Maven)
inside a Docker container, built and executed by AWS CodeBuild, with the image stored
in Amazon ECR for reuse. The suite is chosen with the `TEST_SUITE` environment
variable (a file name under `src/test/resources/testng/`).

Items marked `TODO(mtms)` are placeholders you must replace with real values. Never
commit real credentials, account IDs or tenant URLs.

---

## 1. Prerequisites

- Docker (only needed for local build/run validation).
- AWS CLI v2 with credentials able to push to ECR (for manual pushes only; CodeBuild
  uses its own service role).
- An AWS account permitted to create an ECR repository, a CodeBuild project, an IAM
  role, and SSM Parameter Store SecureString parameters.

Placeholders used in this document:

| Placeholder | Meaning |
|---|---|
| `<AWS_ACCOUNT_ID>` | Target AWS account ID |
| `<AWS_REGION>` | e.g. `ap-south-1` |
| `<ECR_REPOSITORY>` | `mtms-e2e-automation` (suggested; `TODO(mtms)`: confirm) |
| `<ENV>` | Environment segment of SSM paths, e.g. `qa` (`TODO(mtms)`) |
| `<IMAGE_TAG>` | Immutable tag - see section 9 |

## 2. Build the Docker image locally

```bash
# API-only / Selenium Grid image (default)
docker build -t mtms-e2e-automation:local .

# Image that can also run UI suites headless inside the container
docker build --build-arg INSTALL_CHROME=true -t mtms-e2e-automation:local-chrome .
```

The `Dockerfile` is a two-stage build (dependency-resolution layer from `pom.xml`
only, then source copy + `test-compile`) on `maven:3.9-eclipse-temurin-21`. Run as a
non-root user (`apprunner`).

`INSTALL_CHROME=true` installs Google Chrome plus required libraries (amd64 build
host only). chromedriver is resolved at run time by Selenium Manager, which needs
outbound internet access. Leave it `false` for API suites, or for UI suites that use a
remote Selenium Grid (`GRID_URL`) - that is the recommended setup in CodeBuild.

`.dockerignore` excludes `config/local.properties`, `config/*credentials*`, `.env*`,
`target/` and `.git/`, so the image never contains real credentials.

## 3. Run a suite locally in Docker

The container entrypoint is:

```bash
sh -c "exec mvn -B -ntp clean test -DsuiteXmlFile=src/test/resources/testng/${TEST_SUITE:-testng-api.xml}"
```

```bash
docker run --rm \
  -e TEST_SUITE="testng-api.xml" \
  -e TEST_ENV="<ENV>" \
  -e API_BASE_URL="<api-base-url>" \
  -e API_USERNAME="<username>" \
  -e API_PASSWORD="<password>" \
  mtms-e2e-automation:local
```

Environment variables understood by the container (all optional unless your suite
needs them; the framework reads environment variables first, then its property files):

| Variable | Purpose |
|---|---|
| `TEST_SUITE` | Suite file under `src/test/resources/testng/`; default `testng-api.xml`. Examples: `testng-api.xml`, `testng-ui.xml` |
| `TEST_ENV` | Config environment selector |
| `API_BASE_URL` | API base URL |
| `UI_URL` | Web UI URL |
| `UI_BROWSER` | Browser name (e.g. `chrome`) |
| `UI_HEADLESS` | `true`/`false` |
| `GRID_URL` | Remote Selenium Grid URL; use it for UI suites in CodeBuild |
| `PARALLEL_MODE`, `PARALLEL_THREAD_COUNT` | Parallel execution settings |
| `API_USERNAME`, `API_PASSWORD`, `UI_USERNAME`, `UI_PASSWORD` | Secrets (see section 12) |

UI suite examples:

```bash
# Against a remote Selenium Grid (works with the default image)
docker run --rm -e TEST_SUITE=testng-ui.xml -e GRID_URL="<grid-url>" \
  -e UI_URL="<ui-url>" -e UI_USERNAME=... -e UI_PASSWORD=... mtms-e2e-automation:local

# Local headless Chrome (image built with INSTALL_CHROME=true)
docker run --rm --shm-size=1g -e TEST_SUITE=testng-ui.xml -e UI_BROWSER=chrome \
  -e UI_HEADLESS=true -e UI_URL="<ui-url>" -e UI_USERNAME=... -e UI_PASSWORD=... \
  mtms-e2e-automation:local-chrome
```

A non-zero container exit code means the suite failed; nothing here suppresses
failures. To copy reports out of a container:

```bash
CID=$(docker create -e TEST_SUITE=testng-api.xml mtms-e2e-automation:local)
docker start -a "$CID"; EXIT_CODE=$?
mkdir -p target/surefire-reports target/allure-results target/extent
docker cp "$CID":/app/target/surefire-reports/. target/surefire-reports/
docker cp "$CID":/app/target/allure-results/.   target/allure-results/
docker cp "$CID":/app/target/extent/.           target/extent/
docker rm "$CID" > /dev/null
exit $EXIT_CODE
```

This is the pattern both buildspecs use.

## 4. Create the ECR repository

```bash
aws ecr create-repository \
  --repository-name <ECR_REPOSITORY> \
  --region <AWS_REGION> \
  --image-tag-mutability IMMUTABLE
```

Caution: with `IMMUTABLE` tags, ECR rejects re-pushing an existing tag, and the
buildspec also pushes `latest` on every build. Either use `MUTABLE` (simplest), or use
`IMMUTABLE` with the commit-SHA tag only and drop the `latest` push from
`buildspec.yml` (then `buildspec-test-only.yml` needs an explicit `IMAGE_TAG`).
`TODO(mtms)`: decide which policy you want.

## 5. Authenticate Docker to ECR (manual)

```bash
aws ecr get-login-password --region <AWS_REGION> \
  | docker login --username AWS --password-stdin <AWS_ACCOUNT_ID>.dkr.ecr.<AWS_REGION>.amazonaws.com
```

## 6. Build, tag, push (manual)

```bash
docker build -t <ECR_REPOSITORY>:<IMAGE_TAG> .
docker tag <ECR_REPOSITORY>:<IMAGE_TAG> \
  <AWS_ACCOUNT_ID>.dkr.ecr.<AWS_REGION>.amazonaws.com/<ECR_REPOSITORY>:<IMAGE_TAG>
docker push <AWS_ACCOUNT_ID>.dkr.ecr.<AWS_REGION>.amazonaws.com/<ECR_REPOSITORY>:<IMAGE_TAG>
```

In CodeBuild this is automated by `buildspec.yml`.

## 7. Create the CodeBuild project (manual)

- **Source**: this repository (CodeConnections/GitHub, CodeCommit, S3, ...).
- **Environment image**: a CodeBuild-managed image with Docker support (e.g.
  `aws/codebuild/standard:7.0`).
- **Privileged mode**: **must be enabled** - CodeBuild runs a Docker daemon inside the
  build; without it every `docker` command fails.
- **Service role**: permissions from section 11.
- **Buildspec**: `buildspec.yml` (build + push + run) or `buildspec-test-only.yml`
  (pull + run).
- **Environment variables**: section 8. Secrets come from `env.parameter-store`.
- **Artifacts**: optionally configure an S3 location for the `artifacts:` block.
- **VPC**: if the project runs in a VPC, ensure egress to Maven Central, Docker Hub /
  ECR, SSM, and your `GRID_URL` / target environment.

## 8. CodeBuild environment variables

Plaintext, set on the project (Environment > Additional configuration):

| Variable | Example | Purpose |
|---|---|---|
| `AWS_ACCOUNT_ID` | `<AWS_ACCOUNT_ID>` | ECR registry URL |
| `AWS_DEFAULT_REGION` | `<AWS_REGION>` | ECR/SSM region |
| `ECR_REPOSITORY` | `<ECR_REPOSITORY>` | Repository name (not URL) |
| `TEST_SUITE` | `testng-api.xml` | Optional; suite file name |
| `TEST_ENV`, `API_BASE_URL`, `UI_URL`, `UI_BROWSER`, `UI_HEADLESS`, `GRID_URL`, `PARALLEL_MODE`, `PARALLEL_THREAD_COUNT` | per environment | Optional pass-through; forwarded to the container only when set |
| `INSTALL_CHROME` | `true` | Optional (`buildspec.yml`): bake Chrome into the image |

`buildspec-test-only.yml` additionally reads `IMAGE_TAG` (default `latest`).

Override any of these for a single run with "Environment variables override" in Start
build (e.g. `TEST_SUITE=testng-ui.xml`, `GRID_URL=...`).

## 9. Immutable image tagging and the two-project split

Both the image and its run use `$CODEBUILD_RESOLVED_SOURCE_VERSION` (the commit SHA)
as the primary tag, plus `latest`:

```bash
IMAGE_TAG="${CODEBUILD_RESOLVED_SOURCE_VERSION:-manual-$(date +%Y%m%d%H%M%S)}"
```

Recommendation: start with the single `buildspec.yml` project. When runs become
frequent, split into:

- **Image build project** - on source changes (push to `main`), runs `buildspec.yml`.
- **Test execution project** - on demand or on a schedule (section 20), runs
  `buildspec-test-only.yml`, pulling `IMAGE_TAG` (default `latest`, or a pinned SHA).
  Set a different `TEST_SUITE` per project/schedule to run API vs UI suites.

## 10. Execution flow (`buildspec.yml`)

```
Source checkout
  -> aws ecr get-login-password | docker login        (pre_build)
  -> docker build + tag :<commit-sha> and :latest       (build)
  -> docker push both tags                              (post_build; skipped if build failed)
  -> docker create + docker start -a  (mvn clean test -DsuiteXmlFile=.../${TEST_SUITE})
  -> docker cp surefire-reports, allure-results, extent (also when tests fail)
  -> docker rm
  -> exit with the container's exit code                <- CodeBuild PASS/FAIL
```

Failure semantics: the test exit code is captured immediately after `docker start -a`,
reports are copied (a missing report directory only logs a message), and the script
ends with `exit $TEST_EXIT_CODE`. Failed tests therefore fail the build, while reports
are still collected. `maven.test.failure.ignore` must not be set in `pom.xml`.

## 11. IAM permissions (CodeBuild service role)

Least privilege; `Resource: "*"` only where AWS requires it.

```json
{
  "Version": "2012-10-17",
  "Statement": [
    { "Sid": "EcrAuth", "Effect": "Allow",
      "Action": "ecr:GetAuthorizationToken", "Resource": "*" },
    { "Sid": "EcrPullPush", "Effect": "Allow",
      "Action": [
        "ecr:BatchCheckLayerAvailability", "ecr:GetDownloadUrlForLayer",
        "ecr:BatchGetImage", "ecr:PutImage", "ecr:InitiateLayerUpload",
        "ecr:UploadLayerPart", "ecr:CompleteLayerUpload"
      ],
      "Resource": "arn:aws:ecr:<AWS_REGION>:<AWS_ACCOUNT_ID>:repository/<ECR_REPOSITORY>" },
    { "Sid": "SsmAutomationSecrets", "Effect": "Allow",
      "Action": ["ssm:GetParameter", "ssm:GetParameters"],
      "Resource": "arn:aws:ssm:<AWS_REGION>:<AWS_ACCOUNT_ID>:parameter/mtms/<ENV>/automation/*" },
    { "Sid": "KmsDecryptSsmSecureString", "Effect": "Allow",
      "Action": "kms:Decrypt",
      "Resource": "arn:aws:kms:<AWS_REGION>:<AWS_ACCOUNT_ID>:key/<KMS_KEY_ID>" },
    { "Sid": "CloudWatchLogs", "Effect": "Allow",
      "Action": ["logs:CreateLogGroup", "logs:CreateLogStream", "logs:PutLogEvents"],
      "Resource": "arn:aws:logs:<AWS_REGION>:<AWS_ACCOUNT_ID>:log-group:/aws/codebuild/<CODEBUILD_PROJECT_NAME>:*" },
    { "Sid": "CodeBuildTestReports", "Effect": "Allow",
      "Action": [
        "codebuild:CreateReportGroup", "codebuild:CreateReport",
        "codebuild:UpdateReport", "codebuild:BatchPutTestCases"
      ],
      "Resource": "arn:aws:codebuild:<AWS_REGION>:<AWS_ACCOUNT_ID>:report-group/<CODEBUILD_PROJECT_NAME>-*" }
  ]
}
```

Notes:

- `ecr:GetAuthorizationToken` does not support resource-level restriction.
- `kms:Decrypt` is needed for SecureString parameters. With a customer-managed key,
  point it at that key; with the AWS-managed `aws/ssm` key, grant it on that key's
  ARN or confirm your account setup already allows it. `TODO(mtms)`: confirm.
- If `artifacts:` are uploaded to S3, add a scoped `s3:PutObject` statement for that
  bucket/prefix.

## 12. Secrets: SSM Parameter Store

### Option A (default): CodeBuild injects them

Both buildspecs declare:

```yaml
env:
  parameter-store:
    API_USERNAME: "/mtms/<env>/automation/api-username"   # TODO(mtms)
    API_PASSWORD: "/mtms/<env>/automation/api-password"   # TODO(mtms)
    UI_USERNAME:  "/mtms/<env>/automation/ui-username"    # TODO(mtms)
    UI_PASSWORD:  "/mtms/<env>/automation/ui-password"    # TODO(mtms)
```

Replace `<env>` with the real environment and confirm names. CodeBuild resolves them
into environment variables, and the buildspec forwards them to the container with
`-e NAME` (no value on the command line, so they stay out of the build log; CodeBuild
also masks Parameter Store values). The framework reads environment variables first.
A missing parameter fails the build - delete the `UI_*` lines if you only run API
suites.

Create them (not done automatically):

```bash
aws ssm put-parameter --name "/mtms/<ENV>/automation/api-username" \
  --type SecureString --value "<value>" --region <AWS_REGION>
aws ssm put-parameter --name "/mtms/<ENV>/automation/api-password" \
  --type SecureString --value "<value>" --region <AWS_REGION>
# repeat for ui-username / ui-password
```

### Option B: the framework resolves them from SSM itself

If the environment variable `<KEY>_SSM_PARAMETER` is set (for example
`API_PASSWORD_SSM_PARAMETER=/mtms/<env>/automation/api-password`), the framework
fetches that parameter at run time. Use this when you do not want the buildspec to
inject secrets. Requirements:

- Remove the corresponding `env.parameter-store` entries.
- The container needs its own AWS identity with `ssm:GetParameter` on the path and
  `kms:Decrypt` on the key. On ECS/EC2 the task or instance role provides this. Inside
  CodeBuild the nested container does not automatically inherit the build role, so
  you must hand it credentials/region yourself and add `-e <KEY>_SSM_PARAMETER
  -e AWS_REGION` (plus credentials) to the `docker create` list in the buildspec
  (`TODO(mtms)`: not wired by default; Option A is the supported CodeBuild path).

## 13. Buildspec files

- **`buildspec.yml`** - build image, push (SHA tag + `latest`), run suite, collect
  reports.
- **`buildspec-test-only.yml`** - pull an existing image, run suite, collect reports.
- **`buildspec-e2e.yml`** - no Docker: Maven runs directly on the CodeBuild managed image
  (Chrome preinstalled). Used by Quality Hub; see the last section.

## 14. Running a build manually

Console: CodeBuild project > Start build (optionally override environment variables).

```bash
aws codebuild start-build --project-name <codebuild-project-name> --region <AWS_REGION> \
  --environment-variables-override name=TEST_SUITE,value=testng-ui.xml,type=PLAINTEXT
```

## 15. Viewing logs

CodeBuild console: build run > Phase details / Tail logs. CloudWatch Logs:
`/aws/codebuild/<project-name>` (requires the `CloudWatchLogs` statement above).

## 16. Reports

| Output | Location in build | Notes |
|---|---|---|
| TestNG XML | `target/surefire-reports/testng-results.xml` | Published to CodeBuild's **Reports** tab (report group `mtms-suite`, format `TESTNGXML`) |
| Surefire/TestNG | `target/surefire-reports/**` | Also an artifact |
| Allure raw results | `target/allure-results/**` | Artifact; generate the HTML with `allure generate` locally |
| ExtentReports | `target/extent/**` | Artifact (HTML report) |

Artifacts are downloadable when the project has an artifacts location configured.

## 17. Troubleshooting

| Symptom | Likely cause |
|---|---|
| `docker` commands fail immediately | Privileged mode not enabled (section 7) |
| `docker login` 403 | Missing `ecr:GetAuthorizationToken` |
| `docker push` 403 / tag already exists | Missing `EcrPullPush` actions or wrong repo ARN; or immutable repo and re-push of `latest` (section 4) |
| Build fails in `env` / "parameter does not exist" | Placeholder `<env>` not replaced, wrong parameter name, or role lacks `ssm:GetParameters` / `kms:Decrypt` |
| Tests fail with missing username/password | Secrets not forwarded; check the `-e` list and parameter names |
| Suite file not found | `TEST_SUITE` must be a file name under `src/test/resources/testng/`, not a path |
| UI suite cannot start a browser | Image built without `INSTALL_CHROME=true` and no `GRID_URL` set |
| Chrome crashes in container | Increase shared memory (`--shm-size`, already 1g in the buildspecs); the framework must pass headless/no-sandbox options when running as non-root |
| Reports tab empty | Maven failed before Surefire ran (compile error, wrong suite); check logs |
| Build "succeeds" despite failures | `maven.test.failure.ignore=true` or `\|\| true` reintroduced around the test run; neither is used here |
| Dependency download fails at run time | `dependency:go-offline` does not cache every plugin; VPC projects need egress to Maven Central or a mirror |

## 18. Logging

Everything the container prints goes to CodeBuild/CloudWatch logs. Do not log
credentials in tests; the framework's own request/response logging should mask
secrets - verify this for any new logging you add.

## 19. Image layout summary

Working dir `/app`, Maven repo `/app/.m2`, non-root user `apprunner`, default
`TEST_SUITE=testng-api.xml`, entrypoint `sh -c "exec mvn ..."`.

## 20. Scheduling execution

Not configured here. Use an **EventBridge Scheduler / rule** targeting
`codebuild:StartBuild` with a cron/rate expression. With the two-project split, schedule
the test-execution project (`buildspec-test-only.yml`); use separate schedules (or
environment variable overrides in the target input) to run different `TEST_SUITE`
values, e.g. `testng-api.xml` hourly and `testng-ui.xml` nightly.

---

## Why the image keeps the full Maven toolchain

The entrypoint runs `mvn clean test -DsuiteXmlFile=...` so that execution in CI is
identical to a developer's command line (same Surefire/TestNG wiring, same reports).
A JRE-only runtime would require a shaded jar and a custom programmatic TestNG
runner - new execution machinery that would diverge from the documented command. The
two-stage Dockerfile gets the practical benefit instead: a dependency layer cached on
`pom.xml`, so source-only changes rebuild quickly.

## Quality Hub runs (`buildspec-e2e.yml`)

Quality Hub starts one CodeBuild build per run (source version = chosen branch, buildspec override =
`buildspec-e2e.yml`) and reads back the build status, the `e2e-tests` TestNG report, and the CloudWatch log.
It never changes this repository. Suite files must be `.xml` files in `src/test/resources/testng/` on the default
branch (that folder fills Quality Hub's dropdown).

Quality Hub's **Build variables** for this repository (one per line):

```
TEST_SUITE={{suiteXmlFile}}
GIT_REF={{branch}}
MAIL_TO={{startedByEmail}}
MAIL_CC=<address to copy on every report>
```

Variables the buildspec honours (all unset for builds not started from Quality Hub):

| Variable | Effect |
|---|---|
| `TEST_SUITE` | Suite file path (or `api` / `ui`); the build fails clearly if the file does not exist |
| `QH_RUN_ENVIRONMENT` (`dev`/`qa`/`uat`) | Exported as `TEST_ENV`, which selects `config/env/<environment>.properties` |
| `QH_RUN_BROWSER` | Exported as `UI_BROWSER`. Only Chrome is installed; the framework has no Safari support |
| `QH_RUN_GROUPS`, `QH_RUN_EXCLUDED_GROUPS` | `-Dgroups` / `-DexcludedGroups` |
| `QH_RUN_THREAD_COUNT` | Above 1: `PARALLEL_MODE=classes`, `PARALLEL_THREAD_COUNT=<n>` |
| `QH_RUN_TESTS` | **Not honoured** (Surefire ignores the suite file when `-Dtest` is set); a notice is logged |
| `MAIL_TO`, `MAIL_CC` | Report-email recipients and copies (`ci/send_report_email.py`) |

Notes:

- Choosing an environment only changes behaviour once `config/env/<environment>.properties` holds that
  environment's URLs (they are `TODO(mtms)` placeholders today).
- A failing test run fails the build; the test report, Allure report and the email are still produced.
- `testng-selftest.xml` assumes an unmodified environment (no `TEST_ENV`, `API_*` or `UI_*` variables); run it
  locally, not through Quality Hub.
- Quality Hub links a result to a test case by script path: `com.tolaram.mtms.api.<package>.<Class>` or
  `...<Class>#<method>`.

### Setup outside the repository

1. **CodeBuild project:** source = this GitHub repository (GitHub App connection), webhook off, managed image
   `aws/codebuild/standard:7.0` or newer (Linux), compute `BUILD_GENERAL1_MEDIUM` or larger for UI suites,
   buildspec `buildspec-e2e.yml`, **CloudWatch Logs on**, timeout longer than the longest suite.
2. **Parameter Store:** the parameters named in `buildspec-e2e.yml` (`TODO(mtms)`: replace `<env>`), including one
   SecureString with the SMTP settings JSON described at the top of `ci/send_report_email.py`. The CodeBuild
   service role needs `ssm:GetParameters` on them.
3. **Quality Hub role:** `codebuild:StartBuild`, `BatchGetBuilds`, `BatchGetProjects` on the project;
   `codebuild:BatchGetReports`, `DescribeTestCases` on `report-group/<project>-*`; `logs:GetLogEvents` on
   `log-group:/aws/codebuild/<project>:*`.
4. **Git token:** GitHub fine-grained token, this repository only, Contents: Read-only.
5. **Quality Hub > project > Automation > Git Repository:** provider/URL/default branch, CI system AWS CodeBuild,
   region and project from step 1, buildspec path `buildspec-e2e.yml`, the IAM role and token reference, and the
   Build variables above. Then press **Test connection**.

