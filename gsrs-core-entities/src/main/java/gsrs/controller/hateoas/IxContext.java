package gsrs.controller.hateoas;

import java.net.URI;
import java.net.URISyntaxException;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import gsrs.springUtils.StaticContextAccessor;
import lombok.Data;

@Configuration
@Data
public class IxContext {
    
    @Value("${application.host:#{null}}")
    private String host;

    /**
     * Public API path prefix used when the service is mounted below a
     * gateway or servlet context.  Keep relativeBasePath as a fallback for
     * compatibility with deployments that may already use that property.
     */
    @Value("${relativeBaseUrl:${relativeBasePath:}}")
    private String relativeBasePath;
    

    /**
     * Attempts to adapt the received URI (likely as seen by the server)
     * into the URI expected by a client (perhaps through proxies, etc) 
     * @param uri
     * @return
     */
    // TODO: Major link refactoring is required to fix special cases of contexts in
    // web containers, extra prefix contexts, etc
    public URI getEffectiveAdaptedURI(URI uri) {
        URI adapted = uri;
        if(host!=null) {
            String uhost = requestHostAndPort(uri);
            adapted = URI.create(uri.toString().replace(uhost, host));
        }
        return addRelativeBasePath(adapted);
    }
    
    
    public URI getEffectiveAdaptedURI() {
        return getEffectiveAdaptedURI(ServletUriComponentsBuilder.fromCurrentRequestUri().build().toUri());
    }
    
    public URI getEffectiveAdaptedURI(HttpServletRequest req) {
        String url="";
        String queryString = req.getQueryString();
        if(queryString ==null || queryString.isEmpty()){
            url= req.getRequestURL().toString();
        }else {
            url= req.getRequestURL().toString() + "?" + req.getQueryString();
        }
        url=url.replace("^", "%5E")
                .replace("<", "%3C")
                .replace(">", "%3E")
                .replace("[", "%5B")
                .replace("]", "%5D")
                .replace("{", "%7B")
                .replace("}", "%7D")
                .replace("`", "%60");
        return getEffectiveAdaptedURI(URI.create(url));
    }
    
    private String requestHostAndPort(URI uri) {
        StringBuilder apiBuilder = new StringBuilder();
        String host = uri.getHost();
        int port = uri.getPort();
        String scheme = uri.getScheme();
        if(scheme !=null){
            apiBuilder.append(scheme+"://");
        }
        apiBuilder.append(host==null?"localhost": host);
        if(port >=0){
            apiBuilder.append(":"+port);
        }
        return apiBuilder.toString();
    }
    
    public String getEffectiveHostURI() {
        String configHostAndPort = this.getHost();
        StringBuilder apiBuilder = new StringBuilder();
        
        if(configHostAndPort==null) {
            RequestAttributes attrs = RequestContextHolder.getRequestAttributes();

            URI uri = ServletUriComponentsBuilder.fromCurrentRequestUri().build().toUri();
            apiBuilder.append(requestHostAndPort(uri));
        }else {
            apiBuilder.append(configHostAndPort);
        }
        return apiBuilder + normalizedRelativeBasePath();
    }

    private URI addRelativeBasePath(URI uri) {
        String basePath = normalizedRelativeBasePath();
        if(basePath.isEmpty() || uri.getRawPath().equals(basePath)
                || uri.getRawPath().startsWith(basePath + "/")) {
            return uri;
        }
        try {
            String path = basePath + (uri.getRawPath().startsWith("/") ? uri.getRawPath() : "/" + uri.getRawPath());
            return new URI(uri.getScheme(), uri.getUserInfo(), uri.getHost(), uri.getPort(),
                    path, uri.getRawQuery(), uri.getRawFragment());
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("Invalid relativeBaseUrl: " + relativeBasePath, e);
        }
    }

    private String normalizedRelativeBasePath() {
        if(relativeBasePath == null || relativeBasePath.isBlank() || "/".equals(relativeBasePath.trim())) {
            return "";
        }
        String normalized = relativeBasePath.trim();
        if(!normalized.startsWith("/")) {
            normalized = "/" + normalized;
        }
        while(normalized.endsWith("/") && normalized.length() > 1) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }
    
}
