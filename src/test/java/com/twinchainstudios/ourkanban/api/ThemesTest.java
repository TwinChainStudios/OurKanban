package com.twinchainstudios.ourkanban.api;

import com.twinchainstudios.ourkanban.api.core.ApiException;
import com.twinchainstudios.ourkanban.api.service.ThemeCss;
import com.twinchainstudios.ourkanban.api.service.ThemeOps;
import com.twinchainstudios.ourkanban.api.service.ThemePackage;
import com.twinchainstudios.ourkanban.model.auth.User;
import com.twinchainstudios.ourkanban.model.domain.Project;
import com.twinchainstudios.ourkanban.repository.domain.ProjectRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.security.core.context.SecurityContextHolder;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;

class ThemesTest extends ApiTestSupport {

    @Autowired ThemeOps themeOps;
    @Autowired ProjectRepository projects;
    @Autowired TransactionTemplate tx;

    private static byte[] zip(String... pathsAndContents) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            for (int i = 0; i < pathsAndContents.length; i += 2) {
                z.putNextEntry(new ZipEntry(pathsAndContents[i]));
                z.write(pathsAndContents[i + 1].getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
        }
        return out.toByteArray();
    }

    private Res upload(String auth, String prj, String fileName, byte[] bytes) throws Exception {
        MvcResult r = mvc.perform(multipart("/v1/projects/" + prj + "/themes").file(new MockMultipartFile("file", fileName, null, bytes))
                .header("Authorization", auth)).andReturn();
        return new Res(r.getResponse().getStatus(), json.readTree(r.getResponse().getContentAsString()), r);
    }

    private static Map<String, Object> cssTheme(String name, String css) {
        return Map.of("name", name, "files", List.of(Map.of("path", "theme.css", "content", css)));
    }

    // ---------- the history ----------

    @Test
    void uploadsActivateAndCanBeUndone() throws Exception {
        String auth = jwt(user("tina"));
        String prj = project(auth, "Themed");
        assertThat(call(auth, "GET", "/v1/projects/" + prj + "/theme", null).body().get("activeThemeId").isNull()).isTrue();

        Res first = upload(auth, prj, "halloween.zip", zip(
                "halloween/theme.json", "{\"name\":\"Halloween\",\"mode\":\"dark\"}",
                "halloween/theme.css", "body{background:url(img/bat.svg)}",
                "halloween/img/bat.svg", "<svg xmlns='http://www.w3.org/2000/svg'/>",
                "halloween/overlay.html", "<p>boo</p>",
                "__MACOSX/halloween/._theme.css", "x"));
        assertThat(first.status()).as(first.body().toString()).isEqualTo(201);
        assertThat(first.str("/name")).isEqualTo("Halloween");
        assertThat(first.body().get("active").asBoolean()).isTrue();
        assertThat(first.str("/mode")).isEqualTo("dark");
        assertThat(first.str("/overlay")).isEqualTo("overlay.html");
        assertThat(first.body().get("files").size()).isEqualTo(4);

        Res second = upload(auth, prj, "plain.css", "a{color:red}".getBytes());
        assertThat(second.str("/name")).isEqualTo("plain");
        Res list = call(auth, "GET", "/v1/projects/" + prj + "/themes", null);
        assertThat(list.body().get("data").size()).isEqualTo(2);
        assertThat(list.str("/data/0/id")).isEqualTo(second.str("/id"));
        assertThat(list.body().at("/data/1/active").asBoolean()).isFalse();

        Res back = call(auth, "PUT", "/v1/projects/" + prj + "/theme", Map.of("themeId", first.str("/id")));
        assertThat(back.str("/activeThemeId")).isEqualTo(first.str("/id"));
        assertThat(call(auth, "GET", "/v1/projects/" + prj, null).str("/activeThemeId")).isEqualTo(first.str("/id"));

        assertThat(call(auth, "DELETE", "/v1/projects/" + prj + "/themes/" + first.str("/id"), null).status()).isEqualTo(204);
        assertThat(call(auth, "GET", "/v1/projects/" + prj + "/theme", null).body().get("activeThemeId").isNull()).isTrue();

        call(auth, "PUT", "/v1/projects/" + prj + "/theme", Map.of("themeId", second.str("/id")));
        Res off = call(auth, "PUT", "/v1/projects/" + prj + "/theme", "{\"themeId\":null}");
        assertThat(off.status()).isEqualTo(200);
        assertThat(off.body().get("theme").isNull()).isTrue();
        Res log = call(auth, "GET", "/v1/projects/" + prj + "/activity?event=theme.*", null);
        assertThat(log.str("/data/0/event")).isEqualTo("theme.deactivated");
        assertThat(log.body().get("data").size()).isEqualTo(9);

        // Also with themes in it, a project can be deleted.
        assertThat(call(auth, "DELETE", "/v1/projects/" + prj, null).status()).isEqualTo(204);
    }

    @Test
    void contentIsReadyForTheWebAppAndCached() throws Exception {
        String auth = jwt(user("uma"));
        String prj = project(auth, "Content");
        Res t = upload(auth, prj, "t.zip", zip("theme.css", "a{background:url('./img/a b.png')}", "img/a b.png", "png"));
        String path = "/v1/projects/" + prj + "/themes/" + t.str("/id");
        Res content = call(auth, "GET", path + "/content", null);
        assertThat(content.str("/css")).contains("url(\"theme-asset:img/a b.png\")");
        assertThat(content.str("/files/0/data")).isEqualTo(Base64.getEncoder().encodeToString("png".getBytes()));
        String etag = content.raw().getResponse().getHeader("ETag");
        assertThat(call(auth, "GET", path + "/content", null, "If-None-Match", etag).status()).isEqualTo(304);
        assertThat(call(auth, "GET", path + "/file?path=theme.css", null).str("/content")).startsWith("a{");

        byte[] zip = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(path + "/download")
                .header("Authorization", auth)).andReturn().getResponse().getContentAsByteArray();
        assertThat(ThemePackage.read(zip, null).files).containsOnlyKeys("theme.css", "img/a b.png");
    }

    @Test
    void onlyMembersReachThemesAndOnlyTheirOwnersDeleteThem() throws Exception {
        User leader = user("vera"), member = user("walt");
        String auth = jwt(leader), other = jwt(member);
        String prj = project(auth, "Private");
        Res t = call(auth, "POST", "/v1/projects/" + prj + "/themes", cssTheme("One", "a{color:red}"));
        assertThat(t.status()).as(t.body().toString()).isEqualTo(201);
        String path = "/v1/projects/" + prj + "/themes/" + t.str("/id");
        for (String end : List.of("", "/content", "/download", "/file?path=theme.css")) {
            assertThat(call(other, "GET", path + end, null).status()).as(end).isEqualTo(404);
        }
        assertThat(call(other, "PUT", "/v1/projects/" + prj + "/theme", Map.of("themeId", t.str("/id"))).status()).isEqualTo(404);

        // A theme of another project is not reachable through one's own.
        String mine = project(other, "Mine");
        assertThat(call(other, "GET", "/v1/projects/" + mine + "/themes/" + t.str("/id") + "/content", null).status()).isEqualTo(404);
        assertThat(call(other, "PUT", "/v1/projects/" + mine + "/theme", Map.of("themeId", t.str("/id"))).status()).isEqualTo(404);

        tx.executeWithoutResult(s -> projects.findById(Long.valueOf(prj.substring(4))).orElseThrow().getWorkGroup()
                .getUsers().add(users.findById(member.getId()).orElseThrow()));
        Res theirs = call(other, "POST", "/v1/projects/" + prj + "/themes", cssTheme("Two", "a{color:blue}"));
        assertThat(theirs.status()).as(theirs.body().toString()).isEqualTo(201);
        assertThat(call(other, "DELETE", path, null).status()).isEqualTo(403);
        assertThat(call(auth, "DELETE", "/v1/projects/" + prj + "/themes/" + theirs.str("/id"), null).status()).isEqualTo(204);
        assertThat(call(key(member, "read"), "PUT", "/v1/projects/" + prj + "/theme", "{\"themeId\":null}").status()).isEqualTo(403);
    }

    @Test
    void exportedThemesComeBackInactive() throws Exception {
        User u = user("xena");
        String auth = jwt(u);
        String from = project(auth, "From"), to = project(auth, "To");
        call(auth, "POST", "/v1/projects/" + from + "/themes", cssTheme("Old", "a{color:red}"));
        call(auth, "POST", "/v1/projects/" + from + "/themes", cssTheme("New", "a{color:blue}"));
        tx.executeWithoutResult(s -> {
            Project source = projects.findById(Long.valueOf(from.substring(4))).orElseThrow();
            Project target = projects.findById(Long.valueOf(to.substring(4))).orElseThrow();
            List<Map<String, Object>> exported = themeOps.exportThemes(source);
            assertThat(exported).extracting(m -> m.get("active")).containsExactly(false, true);
            exported.forEach(m -> m.put("createdAt", m.get("createdAt").toString())); // as in JSON
            themeOps.importThemes(target, exported);
        });
        Res list = call(auth, "GET", "/v1/projects/" + to + "/themes", null);
        assertThat(list.str("/data/0/name")).isEqualTo("New");
        assertThat(list.str("/data/0/uploadedBy")).isEqualTo(u.getUsername());
        assertThat(call(auth, "GET", "/v1/projects/" + to + "/theme", null).body().get("activeThemeId").isNull()).isTrue();
    }

    // ---------- what a package may contain ----------

    @Test
    void rejectsPackagesThatAreNotThemes() throws Exception {
        List<byte[]> bad = List.of(
                zip("theme.css", "a{}", "../evil.css", "a{}"),
                zip("theme.css", "a{}", "run.exe", "x"),
                zip("readme.md", "nothing to show"),
                zip("theme.json", "{\"styles\":[\"missing.css\"]}"),
                zip("theme.json", "{\"overlay\":\"theme.css\"}", "theme.css", "a{}"),
                zip("theme.json", "not json", "theme.css", "a{}"),
                "PK not really".getBytes());
        for (byte[] b : bad) assertThatThrownBy(() -> ThemePackage.read(b, "t.zip")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> ThemePackage.read("x".getBytes(), "t.js")).isInstanceOf(ApiException.class);
        // 30 MB of zeros in a small zip.
        byte[] bomb = zip("theme.css", "a{}", "big.txt", "\0".repeat(30 * 1024 * 1024));
        assertThat(bomb.length).isLessThan(100_000);
        assertThatThrownBy(() -> ThemePackage.read(bomb, "t.zip")).hasMessageContaining("25 MB");
    }

    // ---------- the stylesheet ----------

    private static String css(String source) {
        return ThemeCss.compile(source, "css/theme.css", Set.of("css/theme.css", "img/a.png", "css/b.svg"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "a{background:url(https://evil.test/x)}",
            "a{background:url( 'https://evil.test/x' )}",
            "a{background:URL(//evil.test/x)}",
            "a{background:u\\72l(https://evil.test/x)}",
            "a{background:\\000075 rl(https://evil.test/x)}",
            "a{background:url(\\68ttps://evil.test/x)}",
            "a{background:url(/api/v1/me)}",
            "a{background:url(\\\\evil.test\\x)}",
            "a{--x:url(https://evil.test/x)}",
            "a{background:image-set('https://evil.test/x' 1x)}",
            "a{background:-webkit-image-set(\"https://evil.test/x\" 1x)}",
            "a{background:im\\61ge-set('https://evil.test/x' 1x)}",
            "a{--x:'https://evil.test/x';background:image-set(var(--x) 1x)}",
            "a{background:image-set(attr(data-x) 1x)}",
            "a{background:image-set(] 'https://evil.test/x' 1x)}",
            "a{background:image-set(type('image/png') 'https://evil.test/x' 1x)}",
            "a{background:src('https://evil.test/x')}",
            "@import 'https://evil.test/x';",
            "@\\69mport 'https://evil.test/x';",
            "@font-face{font-family:x;src:url(https://evil.test/x)}",
            "a{background:×url(https://evil.test/x)}",
            "a{background:5%url(https://evil.test/x)}",
            "a{content:'\\'';background:url(https://evil.test/x)}",
            "/* ' */a{background:url(https://evil.test/x)}",
            "a{background:url(../missing.png)}",
            "a{background:url(../../img/a.png)}",
            "a{background:image-set(",
            "a{color:red",
            "a{content:'x\n}b{background:url(https://evil.test/x)}",
            "/* never closed",
    })
    void refusesWhatLoadsFromOutside(String source) {
        assertThatThrownBy(() -> css(source)).isInstanceOf(ApiException.class);
    }

    @Test
    void leavesTheRestOfCssAlone() {
        for (String same : List.of(
                ".hover\\:bg-accent:hover{color:hsl(var(--primary) / .5)}",
                "@media (min-width:640px){a::before{content:\"url(https://x.test) \\201C\";width:calc(1px + 2em)}}",
                "@font-face{font-family:x;src:local('Arial') format('woff2')}",
                "@keyframes f{from{opacity:0}50%{transform:rotate(1deg)}}a:nth-child(2n+1)>b~c+d{}",
                "@container (width>1px){a[data-part=\"task\" i]{inset:0 auto auto -5px}}",
                "a{mask:linear-gradient(#000,transparent);grid-template-areas:'a b' 'c d'}")) {
            assertThat(css(same)).isEqualTo(same);
        }
        assertThat(css("a{background:url(../img/a.png?v=2)}")).isEqualTo("a{background:url(\"theme-asset:img/a.png\")}");
        assertThat(css("a{filter:url(b.svg#glow)}")).isEqualTo("a{filter:url(\"theme-asset:css/b.svg#glow\")}");
        assertThat(css("a{filter:url(#glow)}")).isEqualTo("a{filter:url(\"#glow\")}");
        assertThat(css("a{background:url('data:image/svg+xml,<svg xmlns=\"x\"/>')}"))
                .isEqualTo("a{background:url(\"data:image/svg+xml,<svg xmlns=\\22 x\\22 />\")}");
        assertThat(css("a{background:image-set('../img/a.png' type('image/png') 1x)}"))
                .isEqualTo("a{background:image-set(url(\"theme-asset:img/a.png\") type('image/png') 1x)}");
    }
}
