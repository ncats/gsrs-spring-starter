package gsrs.controller.hateoas;

import static org.junit.Assert.assertEquals;

import java.net.URI;

import org.junit.Test;

public class IxContextTest {

    @Test
    public void relativeBaseUrlIsAddedToConfiguredHost() {
        IxContext context = new IxContext();
        context.setHost("https://public.example");
        context.setRelativeBasePath("/ginas/app/");

        assertEquals("https://public.example/ginas/app",
                context.getEffectiveHostURI());
        assertEquals("https://public.example/ginas/app/api/v1/substances",
                context.getEffectiveAdaptedURI(URI.create(
                        "http://internal:8080/api/v1/substances")).toString());
    }

    @Test
    public void relativeBaseUrlIsNotDuplicated() {
        IxContext context = new IxContext();
        context.setHost("https://public.example");
        context.setRelativeBasePath("/ginas/app");

        assertEquals("https://public.example/ginas/app/api/v1/substances",
                context.getEffectiveAdaptedURI(URI.create(
                        "http://internal:8080/ginas/app/api/v1/substances")).toString());
    }

    @Test
    public void blankRelativeBaseUrlPreservesCurrentBehavior() {
        IxContext context = new IxContext();
        context.setHost("https://public.example");
        context.setRelativeBasePath("/");

        assertEquals("https://public.example/api/v1/substances",
                context.getEffectiveAdaptedURI(URI.create(
                        "http://internal:8080/api/v1/substances")).toString());
    }
}
