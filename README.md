# ISMD Validator Backend

Spring Boot service (Java 17) that converts vocabularies (Archi XML, EA XMI, Excel, SSP) into OFN Slovníky
JSON-LD / Turtle and validates them with SHACL rules, plus optional corpus-aware (global) checks.

- Module: [`ismd-backend-validator/`](ismd-backend-validator/)
- Validation rules: [`ismd-backend-validator/VALIDATION-RULES.md`](ismd-backend-validator/VALIDATION-RULES.md)
- Callers: the validator frontend (browser, subject to CORS) and `ismd-tool-backend` (server-to-server).
- Internal service: no authentication or rate limiting. Do not expose it publicly.

## Run

```bash
# tests
cd ismd-backend-validator && ./mvnw test

# local, from source (port 8082, profile localhost)
cd ismd-backend-validator && ./mvnw spring-boot:run -Dspring-boot.run.profiles=localhost

# docker (host 8082 -> container 8080)
docker compose -f docker-compose.yml -f docker-compose.build.yml up --build
```

Swagger UI: `/validujeme/swagger-ui.html` · OpenAPI: `/validujeme/v3/api-docs`

## Configuration (environment variables)

| Variable | Default | Notes |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | `production` (Dockerfile) | Must be one of `production`, `stage`, `localhost`, `test`. Any other value fails startup. |
| `CORS_ALLOWED_ORIGINS` | empty | Comma-separated exact frontend origins, e.g. `https://validator.example.gov.cz`. **Required in production/stage**: if empty, all browser cross-origin calls are rejected (a WARN is logged at startup). Not needed for `ismd-tool-backend`. |
| `VALIDATION_GLOBAL_SPARQL_ENDPOINT` | production: `https://data.gov.cz/slovn%C3%ADky/sparql`; otherwise empty (global checks off) | NKD corpus SPARQL endpoint for global rules. Needs outbound access. If unreachable, the checks fail open. |
| `SERVER_SERVLET_CONTEXT_PATH` | `/validujeme` | Base path for all endpoints. |
| `MAX_UPLOAD_FILE_SIZE` | `10MB` | Applies to multipart uploads **and** `fileUrl` downloads. |
| `SSP_SPARQL_ENDPOINT` | `https://xn--slovnk-7va.gov.cz/sparql` | SSP endpoint for `/api/converter/ssp/convert`. |
| `SSP_SPARQL_TIMEOUT_MS` | `60000` | Timeout of one SSP query. A query that fails or times out answers 503 `SPARQL_ENDPOINT_UNAVAILABLE`; after 5 failures in a row a circuit breaker fails SSP conversions fast for 30 s. |
| `VALIDATION_RULES_TIMEOUT_MS` | `10000` | Maximum SHACL execution time for each request. Past it the request answers 422 `VALIDATION_TIMEOUT`. |
| `VALIDATION_RULES_QUEUE_TIMEOUT_MS` | `30000` | Maximum wait for a free SHACL worker before the request is rejected as busy (503 `VALIDATION_BUSY`). |
| `VALIDATION_RULES_POOL_SIZE` | `0` (= max(2, CPUs)) | Number of SHACL worker threads. |
| `VALIDATION_RULES_ENABLE_ONTOLOGY_VIOLATION_DOWNLOAD` | `false` | **Keep `false` in production.** `true` returns output even when validation has ERRORs. |
| `JAVA_TOOL_OPTIONS` | set by Terraform | e.g. `-javaagent:/app/applicationinsights-agent.jar`. The heap is set separately (`MaxRAMPercentage=70`) in the ENTRYPOINT. |
| `APPLICATIONINSIGHTS_CONNECTION_STRING` | set by Terraform | App Insights destination, used only when the agent is enabled. |
| `SPRING_APPLICATION_JSON` | empty | Overrides any property, including the switches for individual validation rules (see below). |

### Turning validation rules on and off

Each rule is switched with `validation.rules.enabled[<rule>]`, where `<rule>` is the rule file name without `.ttl`
(see `src/main/resources/validation/rules/`). The defaults are in `application.properties` and
`application-<profile>.properties`. To override them per environment without a rebuild, set `SPRING_APPLICATION_JSON`.
In Azure this is managed in `ismd-infrastructure`: edit `validator_validation_rules` in
`environments/<env>/terraform.tfvars` and apply; Terraform renders it into this env var. Example value:

```json
{
  "validation.rules.enabled[local-charakteristika-hodnota-regex]": false,
  "validation.rules.enabled[local-název-pojmu]": true
}
```

- Plain env vars such as `VALIDATION_RULES_ENABLED_...` cannot express these keys: rule names contain dashes and
  Czech characters. Inside JSON both are fine, and so is the `[...]` bracket form.
- `SPRING_APPLICATION_JSON` takes priority over both properties files. Rules not listed keep their defaults.
- Rules are loaded at startup, so a change takes effect after a restart (changing a Container App env var
  creates a new revision, which restarts the app).
- Startup fails if a rule enabled here does not exist, so a typo shows up immediately instead of silently
  validating with fewer rules. The startup log lists every rule as `ENABLED` or `DISABLED`.
- Tests follow the same properties files: tests for a disabled rule are skipped
  (`@EnabledIfRulesEnabled`), and the golden test ignores that rule's results.

Outbound network used at runtime:

- `slovník.gov.cz` (SSP import)
- the corpus endpoint (global validation)
- arbitrary HTTPS URLs (`fileUrl` import). Private, loopback and link-local addresses are blocked.

## Health

- Liveness: `/validujeme/actuator/health/liveness`
- Readiness: `/validujeme/actuator/health/readiness`

The app refuses to start if any rule enabled in `application.properties` fails to load, so a broken
rule set never reaches readiness.

## Release & deploy

1. Run the **Release Version** workflow (manual). It cuts `release-vX.Y.Z` from `dev`, runs the tests, and opens a "Release vX.Y.Z" PR to `main`.
2. Merging the PR tags `vX.Y.Z` and publishes `ghcr.io/datagov-cz/ismd-validator-backend:X.Y.Z`. That image is auto-deployed to TEST.
3. PROD: run **Trigger Deployment** manually with environment `prod` and the explicit version.
