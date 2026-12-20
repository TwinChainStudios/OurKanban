# OurKanban
Nuestra herramienta de gestión personal

## Tests

Backend tests use an in-memory H2 database (`src/test/resources/application.properties`), so they run without Docker or MySQL:

```
./mvnw test          # Windows: .\mvnw test
```

- `src/test/java/.../service`: authorization rules of the task, event and column services
- `src/test/java/.../security`: JWT handling, STOMP interceptor, HTTP security config, link URL checks, rate limiting
- `support/IntegrationTest`: base class that creates users, groups and projects; each test is rolled back

CI runs `mvn verify` on every pull request and before every deploy.
