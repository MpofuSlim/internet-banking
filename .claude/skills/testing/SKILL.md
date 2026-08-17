---
name: testing
description: How to write and run tests in online-banking — the JUnit 5 / Mockito / H2 stack, the test-directory layout, paved paths for service / controller / repository / auth-context tests, the JaCoCo coverage floors per package, and the mvn commands. Use when adding or fixing tests, or when a coverage rule fails the build.
---

# Testing — online-banking

Every new feature MUST ship with tests. See the phased test plan under `docs/plans/` for the full strategy and aspirational targets (70% on `service/impl/`, 50% on `controller/`).

## Test stack

- **JUnit 5** runner, **AssertJ** assertions, **Mockito** (with `mockito-inline` for static mocking), **H2** for repository tests.
- **MockMvc** (standalone setup) for controller tests — avoids full Spring context boot.
- **@DataJpaTest** for repository tests — uses `src/test/resources/application.yaml` + `application-test.yaml` to disable config-server and eureka.
- **JaCoCo** enforces coverage floors on `mvn verify` (see `pom.xml` `<rules>`).

## Layout

```
src/test/java/zw/co/innbucks/online/banking/
├── support/
│   ├── TestFixtures.java         # builders for Transaction, Batch, Beneficiary, User, AuthenticatedUser
│   └── MockSecurityContext.java  # setCurrentUser / setDefaultUser / clear
├── util/                         # *UtilTest
├── domain/enums/                 # invariant tests (terminal vs intermediate partitioning)
├── service/impl/                 # @ExtendWith(MockitoExtension.class)
├── repository/                   # @DataJpaTest
├── controller/api/{client|backoffice|admin}/  # MockMvc standalone
├── controller/view/{client|admin|backoffice}/ # MockMvc standalone
└── jobs/                         # Mockito + ReflectionTestUtils for private methods
```

## Paved paths

**Service tests** — `@ExtendWith(MockitoExtension.class)` + `@Mock` dependencies + `new ServiceImpl(...)`. When the service uses `AbstractJpaCrudService.put()`, remember `repository.findById()` must return the entity first:
```java
when(repository.saveAndFlush(any(Entity.class))).thenAnswer(i -> {
    Entity e = i.getArgument(0);
    if (e.getId() == null) e.setId("generated-id");  // simulate UUIDGenerator
    return e;
});
when(repository.findById(anyString())).thenAnswer(i -> Optional.of(entity));
```

**Controller tests** — `MockMvcBuilders.standaloneSetup(controller).build()`. Validation 400s work out of the box (`@Valid` + bean-validation annotations on DTOs). For `ResourceNotFoundException` or other business exceptions, there is no global advice wired in standalone mode — assert on service invocation instead of HTTP status, or register the advice via `.setControllerAdvice(...)`.

**Repository tests** — `@DataJpaTest` + `@ActiveProfiles("test")`. No further properties needed — the test `application.yaml` disables cloud config. Use `TestEntityManager#persistFlushFind` for setup and clear between tests if needed.

**Auth context** — any code path that reads `WebUtil.getCurrentUser()` needs `MockSecurityContext.setDefaultUser()` in `@BeforeEach` and `MockSecurityContext.clear()` in `@AfterEach`. Override authorities per test for permission guards.

**Enum invariants** — when TranStatus gains a new value, the TRANSITION/TERMINAL partitioning test in `TranStatusTest` will fail on purpose, forcing the author to decide which bucket the new state belongs to.

## Coverage expectations

Floors are a **ratchet, not a target**: each sits a couple of points BELOW actual so an unrelated refactor
cannot redden the build, and is raised as coverage grows. **NEVER lower one.** Actuals below are LINE
coverage at the 1.2.0 release cut (2026-07-28).

| Area | Aspirational | Current floor (build fails below) |
|------|-------------|----------------------------------|
| Overall (`BUNDLE`) | — | **55%** (actual 57.4%) |
| `service/impl/` (PACKAGE) | 70% | **62%** (actual 65.1%) |
| `controller/api/client/` (PACKAGE) | 50% | **38%** (actual 40.5%) |
| `controller/api/admin/` (PACKAGE) | 50% | **60%** (actual 62.6% — **fell** from 65.0% in 1.2.0) |
| `controller/api/backoffice/` (PACKAGE) | 50% | **42%** (actual 43.2% — **fell** from 46.0%; ~1pt of headroom) |
| `security/interceptor/` (PACKAGE) | 100% | **95%** (actual 100%) |

⚠️ **The two back-office/admin controller packages went DOWN in 1.2.0** — individuals, profile access, client
features and telegraphic round-2 added controller surface faster than tests. Both still clear their floors, but
`controller/api/backoffice/` has roughly one point of headroom, so **the next untested endpoint there reddens
the build**. Add tests before raising either number; do not "fix" a failure by lowering the floor.

The `security/interceptor/` floor is deliberately high. The package is small and holds
`SessionValidityInterceptor` — the gate that makes deactivation and permission revocation bite on the NEXT
REQUEST instead of at next sign-in. It is the enforcement point for every revocation in the app, and it sat
at **0% coverage** until 2026-07-14. Its tests pin the graduated response (account invalid → END the
session; mandate changed → re-issue the principal, do NOT log them out; profile access withdrawn → return
them to their own profile) and that re-validation happens on **every** authenticated request — the moment
someone "optimises" that into a cache, a revocation goes back to being a promise.

Raise floors in `pom.xml` (never lower) as coverage grows. Each new test-covered controller package should gain its own rule.

## Commands

```bash
# Test only (no coverage check)
mvn test

# Test + coverage check (fails if below floor)
mvn verify

# Single test class
mvn test -Dtest=TransactionServiceImplTest

# Single nested test
mvn test -Dtest='TransactionServiceImplTest$Cancel#pendingTransactionCanBeCancelled'

# HTML coverage report
open target/site/jacoco/index.html
```
