package com.company.ctx.core;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class InputDetectorTest {
    private final InputDetector detector = new InputDetector();

    @Test void gradleCommand()        { assertThat(detect("gradle build", "")).isEqualTo(InputType.GRADLE); }
    @Test void gradlewCommand()       { assertThat(detect("./gradlew test", "")).isEqualTo(InputType.GRADLE); }
    @Test void gradlewBat()           { assertThat(detect("gradlew.bat build", "")).isEqualTo(InputType.GRADLE); }
    @Test void tscCommand()           { assertThat(detect("tsc --noEmit", "")).isEqualTo(InputType.TSC); }
    @Test void npxTscCommand()        { assertThat(detect("npx tsc --noEmit", "")).isEqualTo(InputType.TSC); }
    @Test void jestCommand()          { assertThat(detect("jest", "")).isEqualTo(InputType.JEST); }
    @Test void npxJestCommand()       { assertThat(detect("npx jest --watch", "")).isEqualTo(InputType.JEST); }
    @Test void pnpmJestCommand()      { assertThat(detect("pnpm jest", "")).isEqualTo(InputType.JEST); }
    @Test void dockerComposeCommand() { assertThat(detect("docker compose up", "")).isEqualTo(InputType.DOCKER_COMPOSE); }
    @Test void dockerComposeOld()     { assertThat(detect("docker-compose up -d", "")).isEqualTo(InputType.DOCKER_COMPOSE); }
    @Test void dockerLogsCommand()    { assertThat(detect("docker logs myapp", "")).isEqualTo(InputType.DOCKER_COMPOSE); }
    @Test void npmListCommand()       { assertThat(detect("npm list", "")).isEqualTo(InputType.NPM_LIST); }
    @Test void npmLsCommand()         { assertThat(detect("npm ls --depth=0", "")).isEqualTo(InputType.NPM_LIST); }
    @Test void pnpmListCommand()      { assertThat(detect("pnpm list", "")).isEqualTo(InputType.NPM_LIST); }
    @Test void lsCommand()            { assertThat(detect("ls -la", "")).isEqualTo(InputType.LS); }
    @Test void grepCommand()          { assertThat(detect("grep -r foo src/", "")).isEqualTo(InputType.GREP); }
    @Test void rgCommand()            { assertThat(detect("rg \"import\"", "")).isEqualTo(InputType.GREP); }
    @Test void gitStatusUnchanged()   { assertThat(detect("git status", "")).isEqualTo(InputType.GIT_STATUS); }
    @Test void mvnUnchanged()         { assertThat(detect("mvn test", "")).isEqualTo(InputType.MAVEN); }
    @Test void nullCommandFallsBackToContent() {
        assertThat(detect(null, "diff --git a/Foo.java b/Foo.java")).isEqualTo(InputType.GIT_DIFF);
    }

    @Test void curlCommand()        { assertThat(detect("curl -s https://api.example.com", "")).isEqualTo(InputType.CURL); }
    @Test void wgetCommand()        { assertThat(detect("wget https://example.com/file", "")).isEqualTo(InputType.CURL); }
    @Test void ghPrList()           { assertThat(detect("gh pr list", "")).isEqualTo(InputType.GH_CLI); }
    @Test void ghRunView()          { assertThat(detect("gh run view 12345", "")).isEqualTo(InputType.GH_CLI); }
    @Test void eslintCommand()      { assertThat(detect("eslint src/", "")).isEqualTo(InputType.ESLINT); }
    @Test void npxEslintCommand()   { assertThat(detect("npx eslint src/", "")).isEqualTo(InputType.ESLINT); }
    @Test void pnpmEslintCommand()  { assertThat(detect("pnpm eslint src/", "")).isEqualTo(InputType.ESLINT); }
    @Test void psqlCommand()        { assertThat(detect("psql -U postgres mydb", "")).isEqualTo(InputType.DATABASE); }
    @Test void mysqlCommand()       { assertThat(detect("mysql -u root mydb", "")).isEqualTo(InputType.DATABASE); }
    @Test void sqlplusCommand()     { assertThat(detect("sqlplus user/pass@db", "")).isEqualTo(InputType.DATABASE); }

    @Test void gitLogCommand()         { assertThat(detect("git log", "")).isEqualTo(InputType.GIT_LOG); }
    @Test void gitLogOneline()         { assertThat(detect("git log --oneline", "")).isEqualTo(InputType.GIT_LOG); }
    @Test void gitLogGraph()           { assertThat(detect("git log --graph --oneline", "")).isEqualTo(InputType.GIT_LOG); }
    @Test void gitCommitCommand()      { assertThat(detect("git commit -m \"msg\"", "")).isEqualTo(InputType.GIT_OPERATION); }
    @Test void gitPushCommand()        { assertThat(detect("git push origin main", "")).isEqualTo(InputType.GIT_OPERATION); }
    @Test void gitPullCommand()        { assertThat(detect("git pull", "")).isEqualTo(InputType.GIT_OPERATION); }
    @Test void dockerPsCommand()       { assertThat(detect("docker ps", "")).isEqualTo(InputType.DOCKER); }
    @Test void dockerPsAllCommand()    { assertThat(detect("docker ps -a", "")).isEqualTo(InputType.DOCKER); }
    @Test void dockerImagesCommand()   { assertThat(detect("docker images", "")).isEqualTo(InputType.DOCKER); }
    @Test void dockerImageLsCommand()  { assertThat(detect("docker image ls", "")).isEqualTo(InputType.DOCKER); }
    @Test void kubectlGetPods()        { assertThat(detect("kubectl get pods", "")).isEqualTo(InputType.KUBECTL); }
    @Test void kubectlLogs()           { assertThat(detect("kubectl logs my-pod", "")).isEqualTo(InputType.KUBECTL); }
    @Test void findCommand()           { assertThat(detect("find . -name \"*.java\"", "")).isEqualTo(InputType.FIND); }
    @Test void findBare()              { assertThat(detect("find", "")).isEqualTo(InputType.FIND); }
    @Test void catCommand()            { assertThat(detect("cat application.log", "")).isEqualTo(InputType.CAT); }
    @Test void catPomXml()             { assertThat(detect("cat pom.xml", "")).isEqualTo(InputType.CAT); }

    private InputType detect(String command, String content) {
        return detector.detect(command, content);
    }
}
