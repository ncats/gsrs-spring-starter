package gsrs.controller.hateoas;

import static org.junit.Assert.assertEquals;

import java.net.URI;

import org.junit.Test;

public class LoopbackUrlResolverTest {

    @Test
    public void resolvesPublicPrefixToInternalPrefix() {
        HttpLoopBackConfig config = new HttpLoopBackConfig();
        config.setProtocol("http");
        config.setHostname("localhost");
        config.setPort(8080);
        config.setStripPrefixFromPath("/ginas/app");
        config.setBasePath("/substances");

        IxContext ixContext = new IxContext();
        ixContext.setRelativeBasePath("/ginas/app");

        URI result = new LoopbackUrlResolver(config, ixContext).resolve(URI.create(
                "http://public:8081/ginas/app/api/v1/substances/search?q=sodium#x"));

        assertEquals("http://localhost:8080/substances/api/v1/substances/search?q=sodium#x",
                result.toString());
    }

    @Test
    public void preservesPathWhenNoPrefixesAreConfigured() {
        HttpLoopBackConfig config = new HttpLoopBackConfig();
        config.setProtocol("http");
        config.setHostname("localhost");
        config.setPort(8080);

        assertEquals("http://localhost:8080/api/v1/substances/search",
                new LoopbackUrlResolver(config, new IxContext()).resolve(URI.create(
                        "http://public:8081/api/v1/substances/search")).toString());
    }

    @Test
    public void doesNotStripPartialPrefixMatches() {
        HttpLoopBackConfig config = new HttpLoopBackConfig();
        config.setProtocol("http");
        config.setHostname("localhost");
        config.setPort(8080);
        config.setStripPrefixFromPath("/ginas/app");

        assertEquals("http://localhost:8080/ginas/application/api/v1/substances/search",
                new LoopbackUrlResolver(config, new IxContext()).resolve(URI.create(
                        "http://public:8081/ginas/application/api/v1/substances/search")).toString());
    }
}
