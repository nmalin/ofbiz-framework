/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 *******************************************************************************/
package org.apache.ofbiz.base.component;

import java.io.InputStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.ofbiz.base.config.AbstractConfigElement;
import org.apache.ofbiz.base.config.ConfigurationFactory;
import org.apache.ofbiz.base.config.ConfigurationInterface;
import org.apache.ofbiz.base.config.XmlConfigurationReader;
import org.apache.ofbiz.base.config.XmlFileReader;
import org.apache.ofbiz.base.container.ContainerConfig;
import org.apache.ofbiz.base.location.FlexibleLocation;
import org.apache.ofbiz.base.util.Assert;
import org.apache.ofbiz.base.util.Debug;
import org.apache.ofbiz.base.util.Digraph;
import org.apache.ofbiz.base.util.KeyStoreUtil;
import org.apache.ofbiz.base.util.StringUtil;
import org.apache.ofbiz.base.util.UtilURL;
import org.apache.ofbiz.base.util.UtilValidate;
import org.apache.ofbiz.base.util.UtilXml;
import org.apache.ofbiz.base.util.cache.CacheDeclaration;
import org.apache.ofbiz.base.util.cache.CachePolicy;
import org.w3c.dom.Element;

/**
 * An object that models the <code>&lt;ofbiz-component&gt;</code> element.
 *
 * @see <code>ofbiz-component.xsd</code>
 *
 */
public final class ComponentConfig {

    private static final String MODULE = ComponentConfig.class.getName();
    public static final String OFBIZ_COMPONENT_XML_FILENAME = "ofbiz-component.xml";
    // This map is not a UtilCache instance because there is no strategy or implementation for reloading components.
    private static final ComponentConfigCache COMPONENT_CONFIG_CACHE = new ComponentConfigCache();

    public static Boolean componentExists(String componentName) {
        Assert.notEmpty("componentName", componentName);
        return COMPONENT_CONFIG_CACHE.fromGlobalName(componentName) != null;
    }

    /**
     * Constructs a component predicate checking if it corresponds to a specific name.
     * @param cname  the name of the component to match which can be {@code null}
     *               which means "any" component
     * @return a component predicate for matching a specific component name.
     */
    private static Predicate<ComponentConfig> matchingComponentName(String cname) {
        return cc -> cname == null || cname.equals(cc.getComponentName());
    }

    /**
     * Provides the list of all the classpath information available in components.
     * @return a list of classpath information
     */
    public static List<ClasspathInfo> getAllClasspathInfos() {
        return components()
                .flatMap(cc -> cc.getClasspathInfos().stream())
                .collect(Collectors.toList());
    }

    public static Collection<ComponentConfig> getAllComponents() {
        return COMPONENT_CONFIG_CACHE.values();
    }

    /**
     * Sorts the cached component configurations.
     * @throws ComponentException when a component configuration contains an invalid dependency
     *         or if the dependency graph contains a cycle.
     */
    public static void sortDependencies() throws ComponentException {
        COMPONENT_CONFIG_CACHE.sort();
    }

    public static Stream<ComponentConfig> components() {
        return COMPONENT_CONFIG_CACHE.values().stream();
    }

    /**
     * Provides the list of all the container configuration elements available in components.
     * @return a list of container configuration elements
     */
    public static List<ContainerConfig.Configuration> getAllConfigurations() {
        return components()
                .flatMap(cc -> cc.getConfigurations().stream())
                .collect(Collectors.toList());
    }

    public static List<EntityResourceInfo> getAllEntityResourceInfos(String type) {
        return getAllEntityResourceInfos(type, null);
    }

    /**
     * Provides the list of all the entity resource information matching a type.
     * @param type  the service resource type to match
     * @param name  the name of the component to match
     * @return a list of entity resource information
     */
    public static List<EntityResourceInfo> getAllEntityResourceInfos(String type, String name) {
        return components()
                .filter(matchingComponentName(name))
                .flatMap(cc -> cc.getEntityResourceInfos().stream())
                .filter(eri -> UtilValidate.isEmpty(type) || type.equals(eri.type))
                .collect(Collectors.toList());
    }

    /**
     * Provides the {@code <cache>} declarations of all components, in component load order.
     * @return a list of cache declarations
     */
    public static List<CacheInfo> getAllCacheInfos() {
        return components()
                .flatMap(cc -> cc.getCacheInfos().stream())
                .collect(Collectors.toList());
    }

    /**
     * Provides the list of all the keystore information available in components.
     * @return a list of keystore information
     */
    public static List<UelMappingInfo> getAllUelMappingInfo() {
        return components()
                .flatMap(cc -> cc.getUelMappings().stream())
                .collect(Collectors.toList());
    }

    /**
     * Provides the list of all the keystore information available in components.
     * @return a list of keystore information
     */
    public static List<KeystoreInfo> getAllKeystoreInfos() {
        return components()
                .flatMap(cc -> cc.getKeystoreInfos().stream())
                .collect(Collectors.toList());
    }

    /**
     * Provides the list of all the service resource information matching a type.
     * @param type  the service resource type to match
     * @return a list of service resource information
     */
    public static List<ServiceResourceInfo> getAllServiceResourceInfos(String type) {
        return components()
                .flatMap(cc -> cc.getServiceResourceInfos().stream())
                .filter(sri -> UtilValidate.isEmpty(type) || type.equals(sri.type))
                .collect(Collectors.toList());
    }

    /**
     * Provides the list of all the test-suite information matching a component name.
     * @param name  the name of the component to match where {@code null} means "any"
     * @return a list of test-suite information
     */
    public static List<TestSuiteInfo> getAllTestSuiteInfos(String name) {
        return components()
                .filter(matchingComponentName(name))
                .flatMap(cc -> cc.getTestSuiteInfos().stream())
                .collect(Collectors.toList());
    }

    /**
     * Provides the list of all the web-app information in components
     * @return a list of web-app information
     */
    public static List<WebappInfo> getAllWebappResourceInfos() {
        return components()
                .flatMap(cc -> cc.getWebappInfos().stream())
                .collect(Collectors.toList());
    }

    /**
     * Provides the already loaded configuration of a component. This is a pure lookup: it never
     * loads a component, so a name that is not cached is an error.
     * @param globalName  the global name of the component
     * @return the cached component configuration
     * @throws ComponentException when no component with that name has been loaded
     */
    public static ComponentConfig getComponentConfig(String globalName) throws ComponentException {
        ComponentConfig componentConfig = null;
        if (globalName != null && !globalName.isEmpty()) {
            componentConfig = COMPONENT_CONFIG_CACHE.fromGlobalName(globalName);
        }
        if (componentConfig == null) {
            throw new ComponentException("No component found named : " + globalName);
        }
        return componentConfig;
    }

    public static ComponentConfig getComponentConfig(String globalName, String rootLocation) throws ComponentException {
        ComponentConfig componentConfig;
        if (globalName != null && !globalName.isEmpty()) {
            componentConfig = COMPONENT_CONFIG_CACHE.fromGlobalName(globalName);
            if (componentConfig != null) {
                return componentConfig;
            }
        }
        if (rootLocation != null && !rootLocation.isEmpty()) {
            componentConfig = COMPONENT_CONFIG_CACHE.fromRootLocation(rootLocation);
            if (componentConfig != null) {
                return componentConfig;
            }
        }
        if (rootLocation == null) {
            // Do we really need to do this?
            throw new ComponentException("No component found named : " + globalName);
        }
        componentConfig = new ComponentConfig(globalName, rootLocation);
        if (componentConfig.enabled()) {
            COMPONENT_CONFIG_CACHE.put(componentConfig);
        }
        return componentConfig;
    }

    static String getFullLocation(String componentName, String resourceLoaderName, String location) throws ComponentException {
        ComponentConfig cc = getComponentConfig(componentName);
        return cc.getFullLocation(resourceLoaderName, location);
    }

    /**
     * Provides the first key-store matching a name from a specific component.
     * @param componentName  the name of the component to match which can be {@code null}
     * @param keystoreName  the name of the key-store to match which can be {@code null}
     * @return the first key-store matching both {@code componentName} and {@code keystoreName}.
     */
    public static KeystoreInfo getKeystoreInfo(String componentName, String keystoreName) {
        return components()
                .filter(cc -> componentName != null && componentName.equals(cc.getComponentName()))
                .flatMap(cc -> cc.getKeystoreInfos().stream())
                .filter(ks -> keystoreName != null && keystoreName.equals(ks.getName()))
                .findFirst()
                .orElse(null);
    }

    public static String getRootLocation(String componentName) throws ComponentException {
        ComponentConfig cc = getComponentConfig(componentName);
        return cc.rootLocation().toString();
    }

    static InputStream getStream(String componentName, String resourceLoaderName, String location) throws ComponentException {
        ComponentConfig cc = getComponentConfig(componentName);
        return cc.getStream(resourceLoaderName, location);
    }

    public static URL getURL(String componentName, String resourceLoaderName, String location) throws ComponentException {
        ComponentConfig cc = getComponentConfig(componentName);
        return cc.getURL(resourceLoaderName, location);
    }

    public static WebappInfo getWebAppInfo(String serverName, String contextRoot) {
        if (serverName == null || contextRoot == null) {
            return null;
        }
        ComponentConfig.WebappInfo info = null;
        for (ComponentConfig cc : getAllComponents()) {
            for (WebappInfo wInfo : cc.getWebappInfos()) {
                if (serverName.equals(wInfo.server) && contextRoot.equals(wInfo.getContextRoot())) {
                    info = wInfo;
                }
            }
        }
        return info;
    }

    // ========== ComponentConfig instance ==========

    private final String globalName;
    private final Path rootLocation;
    private final String componentName;
    private final boolean enabled;
    private final Map<String, ResourceLoaderInfo> resourceLoaderInfos;
    private final List<ClasspathInfo> classpathInfos;
    private final List<String> dependsOnInfos;
    private final List<EntityResourceInfo> entityResourceInfos;
    private final List<ServiceResourceInfo> serviceResourceInfos;
    private final List<TestSuiteInfo> testSuiteInfos;
    private final List<KeystoreInfo> keystoreInfos;
    private final List<WebappInfo> webappInfos;
    private final List<UelMappingInfo> uelMappings;
    private final List<CacheInfo> cacheInfos;
    private final List<ContainerConfig.Configuration> configurations;

    /**
     * Instantiates a component configuration from a {@link ComponentConfig.Builder builder} object.
     * This allows instantiating component configuration without an XML entity object,
     * which is useful for example when writing unit tests.
     * @param b the component configuration builder
     */
    private ComponentConfig(Builder b) {
        this.globalName = b.globalName;
        String rootLocation = (b.rootLocation == null) ? "" : b.rootLocation;
        this.rootLocation = Paths.get(rootLocation.replace('\\', '/')).normalize().toAbsolutePath();
        this.componentName = b.componentName;
        this.enabled = b.enabled;
        this.resourceLoaderInfos = b.resourceLoaderInfos;
        this.classpathInfos = (b.classpathInfos == null) ? Collections.emptyList() : b.classpathInfos;
        this.dependsOnInfos = (b.dependsOnInfos == null) ? Collections.emptyList() : b.dependsOnInfos;
        this.entityResourceInfos = b.entityResourceInfos;
        this.serviceResourceInfos = b.serviceResourceInfos;
        this.testSuiteInfos = b.testSuiteInfos;
        this.keystoreInfos = b.keystoreInfos;
        this.webappInfos = b.webappInfos;
        this.configurations = b.configurations;
        this.uelMappings = b.uelMappings;
        this.cacheInfos = (b.cacheInfos == null) ? Collections.emptyList() : b.cacheInfos;
    }

    /**
     * Builder for component configuration.
     */
    public static final class Builder {
        private String globalName;
        private String rootLocation;
        private String componentName;
        private boolean enabled = true;
        private Map<String, ResourceLoaderInfo> resourceLoaderInfos;
        private List<ClasspathInfo> classpathInfos;
        private List<String> dependsOnInfos;
        private List<EntityResourceInfo> entityResourceInfos;
        private List<ServiceResourceInfo> serviceResourceInfos;
        private List<TestSuiteInfo> testSuiteInfos;
        private List<KeystoreInfo> keystoreInfos;
        private List<WebappInfo> webappInfos;
        private List<UelMappingInfo> uelMappings;
        private List<CacheInfo> cacheInfos;
        private List<ContainerConfig.Configuration> configurations;

        public Builder globalName(String name) {
            this.globalName = name;
            return this;
        }

        public Builder rootLocation(String rootLocation) {
            this.rootLocation = rootLocation;
            return this;
        }

        public Builder componentName(String componentName) {
            this.componentName = componentName;
            return this;
        }

        public Builder enabled(boolean enabled) {
            this.enabled = enabled;
            return this;
        }

        public Builder resourceLoaderInfos(Map<String, ResourceLoaderInfo> resourceLoaderInfos) {
            this.resourceLoaderInfos = resourceLoaderInfos;
            return this;
        }

        public Builder classpathInfos(List<ClasspathInfo> classpathInfos) {
            this.classpathInfos = classpathInfos;
            return this;
        }

        public Builder dependsOnInfos(List<String> dependsOnInfos) {
            this.dependsOnInfos = dependsOnInfos;
            return this;
        }

        public Builder entityResourceInfos(List<EntityResourceInfo> entityResourceInfos) {
            this.entityResourceInfos = entityResourceInfos;
            return this;
        }

        public Builder serviceResourceInfos(List<ServiceResourceInfo> serviceResourceInfos) {
            this.serviceResourceInfos = serviceResourceInfos;
            return this;
        }

        public Builder testSuiteInfos(List<TestSuiteInfo> testSuiteInfos) {
            this.testSuiteInfos = testSuiteInfos;
            return this;
        }

        public Builder keystoreInfos(List<KeystoreInfo> keystoreInfos) {
            this.keystoreInfos = keystoreInfos;
            return this;
        }

        public Builder webappInfos(List<WebappInfo> webappInfos) {
            this.webappInfos = webappInfos;
            return this;
        }

        public Builder cacheInfos(List<CacheInfo> cacheInfos) {
            this.cacheInfos = cacheInfos;
            return this;
        }

        public Builder uelMappings(List<UelMappingInfo> uelMappings) {
            this.uelMappings = uelMappings;
            return this;
        }

        public Builder configurations(List<ContainerConfig.Configuration> configurations) {
            this.configurations = configurations;
            return this;
        }

        public ComponentConfig create() {
            return new ComponentConfig(this);
        }
    }

    /**
     * Instantiates a component config from a component name and a root location.
     * @param globalName  the global name of the component which can be {@code null}
     * @param rootLocation  the root location of the component
     * @throws ComponentException when component directory does not exist or if the
     *         {@code ofbiz-component.xml} file of that component is not properly defined
     * @throws NullPointerException when {@code rootLocation} is {@code null}
     */
    private ComponentConfig(String globalName, String rootLocation) throws ComponentException {
        this.rootLocation = Paths.get(rootLocation.replace('\\', '/')).normalize().toAbsolutePath();
        String xmlFilename = this.rootLocation.resolve(OFBIZ_COMPONENT_XML_FILENAME).toString();
        URL xmlUrl = UtilURL.fromFilename(xmlFilename);
        Element componentElement = null;
        String xmlName = UtilValidate.isNotEmpty(globalName) ? globalName : null;
        if (xmlUrl != null) {
            try {
                componentElement = XmlFileReader.readUrl(xmlUrl);
            } catch (RuntimeException e) {
                throw new ComponentException("Error reading the component config file: " + xmlUrl, e);
            }
            xmlName = componentElement.getAttribute("name");
        }
        ConfigurationInterface config = ConfigurationFactory.getInstance();
        if (UtilValidate.isEmpty(xmlName)) {
            throw new ComponentException("Could not find the " + OFBIZ_COMPONENT_XML_FILENAME
                    + " configuration file in the component root location: " + rootLocation);
        }
        // Register the component file under a logical resource name so that it can be overloaded through the
        // HOCON config overload mechanism (path ofbiz-component.<componentName>.ofbiz-component...).
        String resourceName = ComponentConfigGetter.resourceNameFor(xmlName);
        if (componentElement != null) {
            if (Files.notExists(this.rootLocation)) {
                throw new ComponentException("The component root location does not exist: " + rootLocation);
            } else if (!Files.isDirectory(this.rootLocation)) {
                throw new ComponentException("The component root location is not a directory: " + rootLocation);
            }
            config.registerResourceReader(resourceName, new XmlConfigurationReader(xmlUrl));
        } else if (config.hasConfigPath(resourceName, ComponentConfigGetter.ROOT_X_PATH, "name")) {
            // Component defined only through the HOCON config overload: use an empty XML document as base source.
            config.registerResourceReader(resourceName, XmlConfigurationReader.empty("ofbiz-component"));
        } else {
            throw new ComponentException("Could not find the " + OFBIZ_COMPONENT_XML_FILENAME
                    + " configuration file in the component root location: " + rootLocation);
        }
        ComponentConfigGetter getter = ComponentConfigGetter.forComponent(xmlName);
        componentName = getter.getValue(ComponentConfigGetter.ROOT_X_PATH + "/@name", xmlName, String.class);
        String xmlEnabled = componentElement == null ? "" : componentElement.getAttribute("enabled");
        String enabledAttribute = getter.getValue(ComponentConfigGetter.ROOT_X_PATH + "/@enabled",
                xmlEnabled.isEmpty() ? "true" : xmlEnabled, String.class);
        enabled = "true".equalsIgnoreCase(enabledAttribute);
        this.globalName = UtilValidate.isEmpty(globalName) ? componentName : globalName;
        dependsOnInfos = Collections.unmodifiableList(
                collectConfigElements(getter, componentElement, DependsOnInfo.class).stream()
                        .map(DependsOnInfo::getComponentName)
                        .collect(Collectors.toList()));
        List<ClasspathInfo> classpathList = new ArrayList<>();
        for (ClasspathInfo classpathInfo : collectConfigElements(getter, componentElement, ClasspathInfo.class)) {
            try {
                classpathInfo.bindAndValidate(this);
                classpathList.add(classpathInfo);
            } catch (IllegalArgumentException e) {
                Debug.logWarning("Ignoring an invalid <classpath> element of component [" + getGlobalName()
                        + "]: " + e.getMessage(), MODULE);
            }
        }
        classpathInfos = Collections.unmodifiableList(classpathList);
        entityResourceInfos = bindAll(collectConfigElements(getter, componentElement, EntityResourceInfo.class));
        serviceResourceInfos = bindAll(collectConfigElements(getter, componentElement, ServiceResourceInfo.class));
        testSuiteInfos = bindAll(collectConfigElements(getter, componentElement, TestSuiteInfo.class));
        keystoreInfos = bindAll(collectConfigElements(getter, componentElement, KeystoreInfo.class));
        uelMappings = bindAll(collectConfigElements(getter, componentElement, UelMappingInfo.class));
        cacheInfos = Collections.unmodifiableList(collectConfigElements(getter, componentElement, CacheInfo.class));
        resourceLoaderInfos = collectConfigElements(getter, componentElement, ResourceLoaderInfo.class).stream()
                .collect(Collectors.collectingAndThen(
                        Collectors.toMap(ResourceLoaderInfo::getName, rli -> rli),
                        Collections::unmodifiableMap));
        webappInfos = componentElement == null
                ? Collections.emptyList()
                : collectElements(componentElement, "webapp", WebappInfo::new);
        configurations = componentElement == null
                ? Collections.emptyList()
                : ContainerConfig.getConfigurations(componentElement);
        if (Debug.verboseOn()) {
            Debug.logVerbose("Read component config : [" + rootLocation + "]", MODULE);
        }
    }

    /**
     * Collects the child elements of the component root element through the config overload mechanism: elements are
     * read from the XML file and merged with (or replaced by) the HOCON config overload when present.
     *
     * @param getter           the config getter of this component
     * @param componentElement the XML root element, or {@code null} for a component defined only through config overload
     * @param targetClass      the class of the child elements to collect
     * @return the list of collected elements
     */
    private <T extends AbstractConfigElement> List<T> collectConfigElements(ComponentConfigGetter getter,
                                                                            Element componentElement, Class<T> targetClass) {
        return getter.getSubElementsAsListEntries(ComponentConfigGetter.ROOT_X_PATH, componentElement, targetClass);
    }

    private <T extends ResourceInfo> List<T> bindAll(List<T> infos) {
        infos.forEach(info -> info.bind(this));
        return Collections.unmodifiableList(infos);
    }

    private static String asString(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    /**
     * Constructs an immutable list of objects from the the childs of an XML element.
     * @param ofbizComponentElement  the XML element containing the childs
     * @param elemName  the name of the child elements to collect
     * @param mapper  the constructor use to map child elements to objects
     * @return an immutable list of objects corresponding to {@code mapper}
     */
    private <T> List<T> collectElements(Element ofbizComponentElement, String elemName,
            BiFunction<ComponentConfig, Element, T> mapper) {
        return UtilXml.childElementList(ofbizComponentElement, elemName).stream()
                .flatMap(element -> {
                    try {
                        return Stream.of(mapper.apply(this, element));
                    } catch (IllegalArgumentException e) {
                        Debug.logWarning("Ignoring an invalid <" + elemName + "> element of component [" + getGlobalName()
                                + "]: " + e.getMessage(), MODULE);
                        return Stream.empty();
                    }
                })
                .collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList));
    }

    public boolean enabled() {
        return this.enabled;
    }

    /**
     * Provides the list of class path information.
     * @return an immutable list containing the class path information.
     */
    public List<ClasspathInfo> getClasspathInfos() {
        return this.classpathInfos;
    }

    public String getComponentName() {
        return this.componentName;
    }

    public List<ContainerConfig.Configuration> getConfigurations() {
        return this.configurations;
    }

    private List<EntityResourceInfo> getEntityResourceInfos() {
        return this.entityResourceInfos;
    }

    private String getFullLocation(String resourceLoaderName, String location) throws ComponentException {
        ResourceLoaderInfo resourceLoaderInfo = resourceLoaderInfos.get(resourceLoaderName);
        if (resourceLoaderInfo == null) {
            throw new ComponentException("Could not find resource-loader named: " + resourceLoaderName);
        }
        StringBuilder buf = new StringBuilder();
        // pre-pend component root location if this is a type component resource-loader
        if ("component".equals(resourceLoaderInfo.type)) {
            buf.append(rootLocation);
            buf.append('/');
        }

        if (UtilValidate.isNotEmpty(resourceLoaderInfo.prependEnv)) {
            String propValue = System.getProperty(resourceLoaderInfo.prependEnv);
            if (propValue == null) {
                String errMsg = "The Java environment (-Dxxx=yyy) variable with name "
                        + resourceLoaderInfo.prependEnv + " is not set, cannot load resource.";
                Debug.logError(errMsg, MODULE);
                throw new IllegalArgumentException(errMsg);
            }
            buf.append(propValue);
        }
        if (UtilValidate.isNotEmpty(resourceLoaderInfo.prefix)) {
            buf.append(resourceLoaderInfo.prefix);
        }
        buf.append(location);
        return buf.toString();
    }

    public String getGlobalName() {
        return this.globalName;
    }

    /**
     * Provides the list of dependent components.
     * @return an immutable list containing the dependency information.
     */
    public List<String> getDependsOn() {
        return this.dependsOnInfos;
    }

    private List<KeystoreInfo> getKeystoreInfos() {
        return this.keystoreInfos;
    }

    private List<CacheInfo> getCacheInfos() {
        return this.cacheInfos;
    }

    private List<UelMappingInfo> getUelMappings() {
        return this.uelMappings;
    }

    public Map<String, ResourceLoaderInfo> getResourceLoaderInfos() {
        return this.resourceLoaderInfos;
    }

    /**
     * Provides the root location of the component definition.
     * @return a normalized absolute path
     */
    public Path rootLocation() {
        return rootLocation;
    }

    private List<ServiceResourceInfo> getServiceResourceInfos() {
        return this.serviceResourceInfos;
    }

    private InputStream getStream(String resourceLoaderName, String location) throws ComponentException {
        URL url = getURL(resourceLoaderName, location);
        try {
            return url.openStream();
        } catch (java.io.IOException e) {
            throw new ComponentException("Error opening resource at location [" + url.toExternalForm() + "]", e);
        }
    }

    private List<TestSuiteInfo> getTestSuiteInfos() {
        return this.testSuiteInfos;
    }

    public URL getURL(String resourceLoaderName, String location) throws ComponentException {
        ResourceLoaderInfo resourceLoaderInfo = resourceLoaderInfos.get(resourceLoaderName);
        if (resourceLoaderInfo == null) {
            throw new ComponentException("Could not find resource-loader named: " + resourceLoaderName);
        }
        if ("component".equals(resourceLoaderInfo.type) || "file".equals(resourceLoaderInfo.type)) {
            String fullLocation = getFullLocation(resourceLoaderName, location);
            URL fileUrl = UtilURL.fromFilename(fullLocation);
            if (fileUrl == null) {
                throw new ComponentException("File Resource not found: " + fullLocation);
            }
            return fileUrl;
        } else if ("classpath".equals(resourceLoaderInfo.type)) {
            String fullLocation = getFullLocation(resourceLoaderName, location);
            URL url = UtilURL.fromResource(fullLocation);
            if (url == null) {
                throw new ComponentException("Classpath Resource not found: " + fullLocation);
            }
            return url;
        } else if ("url".equals(resourceLoaderInfo.type)) {
            String fullLocation = getFullLocation(resourceLoaderName, location);
            URL url = null;
            try {
                url = FlexibleLocation.resolveLocation(location);
            } catch (java.net.MalformedURLException e) {
                throw new ComponentException("Error with malformed URL while trying to load URL resource at location [" + fullLocation + "]", e);
            }
            if (url == null) {
                throw new ComponentException("URL Resource not found: " + fullLocation);
            }
            return url;
        } else {
            throw new ComponentException("The resource-loader type is not recognized: " + resourceLoaderInfo.type);
        }
    }

    public List<WebappInfo> getWebappInfos() {
        return this.webappInfos;
    }

    public boolean isFileResource(ResourceInfo resourceInfo) throws ComponentException {
        return isFileResourceLoader(resourceInfo.loader);
    }

    boolean isFileResourceLoader(String resourceLoaderName) throws ComponentException {
        ResourceLoaderInfo resourceLoaderInfo = resourceLoaderInfos.get(resourceLoaderName);
        if (resourceLoaderInfo == null) {
            throw new ComponentException("Could not find resource-loader named: " + resourceLoaderName);
        }
        return "file".equals(resourceLoaderInfo.type) || "component".equals(resourceLoaderInfo.type);
    }

    /**
     * An object that models the <code>&lt;classpath&gt;</code> element.
     * @see <code>ofbiz-component.xsd</code>
     */
    public static final class ClasspathInfo extends AbstractConfigElement {
        public static final String ELEMENT_NAME = "classpath";

        private ComponentConfig componentConfig;
        private final Type type;
        private final Path location;

        private ClasspathInfo(Element element, String xPathParent) {
            this.type = Type.of(element.getAttribute("type"));
            String loc = element.getAttribute("location").replace('\\', '/');
            this.location = Paths.get(loc.startsWith("/") ? loc.substring(1) : loc).normalize();
        }

        private ClasspathInfo(Map<String, Object> configMap, String xPath) {
            this.type = Type.of(asString(configMap.get("type")));
            String loc = asString(configMap.get("location")).replace('\\', '/');
            this.location = Paths.get(loc.startsWith("/") ? loc.substring(1) : loc).normalize();
        }

        public static ClasspathInfo loadFromXml(Element element, String xPathParent) {
            return new ClasspathInfo(element, xPathParent);
        }

        public static ClasspathInfo loadFromConfig(Map<String, Object> configMap, String xPath) {
            return new ClasspathInfo(configMap, xPath);
        }

        /**
         * Binds this classpath to its component and validates the location against the component root location.
         *
         * @param componentConfig the component owning this classpath
         */
        private void bindAndValidate(ComponentConfig componentConfig) {
            this.componentConfig = componentConfig;
            Path fullLocation = componentConfig.rootLocation().resolve(location);
            switch (type) {
            case DIR:
                if (!Files.isDirectory(fullLocation)) {
                    String msg = String.format("Classpath location '%s' is not a valid directory", location);
                    throw new IllegalArgumentException(msg);
                }
                break;
            case JAR:
                if (Files.notExists(fullLocation)) {
                    String msg = String.format("Classpath location '%s' does not exist", location);
                    throw new IllegalArgumentException(msg);
                }
                break;
            }
        }

        public ComponentConfig componentConfig() {
            return componentConfig;
        }

        public Type type() {
            return type;
        }

        public Path location() {
            return componentConfig.rootLocation().resolve(location);
        }

        @Override
        public String getName() {
            return type + ":" + location;
        }

        @Override
        public boolean allowMultipleSources() {
            return false;
        }

        public enum Type {
            DIR, JAR;

            private static Type of(String type) {
                if ("jar".equals(type) || "dir".equals(type)) {
                    return valueOf(type.toUpperCase());
                } else {
                    throw new IllegalArgumentException("Classpath type '" + type + "' is not supported; '");
                }
            }
        }
    }

    @Override
    public String toString() {
        return "<ComponentConfig name=" + this.globalName + " />";
    }

    // ComponentConfig instances need to be looked up by their global name and root location,
    // so this class encapsulates the Maps and synchronization code required to do that.
    static final class ComponentConfigCache {
        // Key is the global name.
        private final Map<String, ComponentConfig> componentConfigs = new LinkedHashMap<>();
        // Root location mapped to global name.
        private final Map<String, String> componentLocations = new HashMap<>();
        /** Sorted component configurations (based on depends-on declaration if ofbiz-component.xml). */
        private List<ComponentConfig> componentConfigsSorted;

        private synchronized ComponentConfig fromGlobalName(String globalName) {
            return componentConfigs.get(globalName);
        }

        private synchronized ComponentConfig fromRootLocation(String rootLocation) {
            String globalName = componentLocations.get(rootLocation);
            if (globalName == null) {
                return null;
            }
            return componentConfigs.get(globalName);
        }

        synchronized ComponentConfig put(ComponentConfig config) {
            String globalName = config.getGlobalName();
            String fileLocation = config.rootLocation().toString();
            componentLocations.put(fileLocation, globalName);
            return componentConfigs.put(globalName, config);
        }

        /**
         * Provides a sequence of cached component configurations.
         * <p>the order of the sequence is arbitrary unless the {@link #sort())} has been invoked beforehand.
         * @return the list of cached component configurations
         */
        synchronized List<ComponentConfig> values() {
            // When the configurations have not been sorted use arbitrary order.
            List<ComponentConfig> res = (componentConfigsSorted == null)
                    ? new ArrayList<>(componentConfigs.values())
                    : componentConfigsSorted;
            return Collections.unmodifiableList(res);
        }

        /**
         * Provides the stored dependencies as component configurations.
         * <p>Handle invalid dependencies by creating dummy component configurations.
         * @param the component configuration containing dependencies
         * @return a collection of component configurations dependencies.
         */
        private Collection<ComponentConfig> componentConfigDeps(ComponentConfig cc) {
            return cc.getDependsOn().stream()
                    .map(dep -> {
                        ComponentConfig storedCc = componentConfigs.get(dep);
                        return (storedCc != null) ? storedCc : new Builder().globalName(dep).create();
                    })
                    .collect(Collectors.toList());
        }

        /**
         * Sorts the component configurations based on their “depends-on” XML elements.
         */
        synchronized void sort() throws ComponentException {
            /* Create the dependency graph specification with a LinkedHashMap to preserve
               implicit dependencies defined by `component-load.xml` files. */
            Map<ComponentConfig, Collection<ComponentConfig>> graphSpec = new LinkedHashMap<>();
            componentConfigs.values().forEach(cc -> {
                graphSpec.put(cc, componentConfigDeps(cc));
            });
            try {
                componentConfigsSorted = new Digraph<>(graphSpec).sort();
            } catch (IllegalArgumentException | IllegalStateException e) {
                throw new ComponentException("failed to initialize components", e);
            }
        }
    }

    /**
     * An object that models the <code>&lt;depends-on&gt;</code> element.
     * @see <code>ofbiz-component.xsd</code>
     */
    public static final class DependsOnInfo extends AbstractConfigElement {
        public static final String ELEMENT_NAME = "depends-on";
        public static final String ELEMENT_FIELD_ID_NAME = "component-name";

        private final String componentName;

        private DependsOnInfo(Element element, String xPathParent) {
            this.componentName = element.getAttribute(ELEMENT_FIELD_ID_NAME);
        }

        private DependsOnInfo(Map<String, Object> configMap, String xPath) {
            String name = asString(configMap.get(ELEMENT_FIELD_ID_NAME));
            this.componentName = !name.isEmpty() ? name : getNameFromXPath(xPath);
        }

        public static DependsOnInfo loadFromXml(Element element, String xPathParent) {
            return new DependsOnInfo(element, xPathParent);
        }

        public static DependsOnInfo loadFromConfig(Map<String, Object> configMap, String xPath) {
            return new DependsOnInfo(configMap, xPath);
        }

        public String getComponentName() {
            return componentName;
        }

        @Override
        public String getName() {
            return componentName;
        }

        @Override
        public boolean allowMultipleSources() {
            return false;
        }
    }

    /**
     * An object that models the <code>&lt;entity-resource&gt;</code> element.
     * @see <code>ofbiz-component.xsd</code>
     */
    public static final class EntityResourceInfo extends ResourceInfo {
        public static final String ELEMENT_NAME = "entity-resource";

        private final String type;
        private final String readerName;

        private EntityResourceInfo(Element element, String xPathParent) {
            super(element, xPathParent);
            this.type = element.getAttribute("type");
            this.readerName = element.getAttribute("reader-name");
        }

        private EntityResourceInfo(Map<String, Object> configMap, String xPath) {
            super(configMap, xPath);
            this.type = asString(configMap.get("type"));
            this.readerName = asString(configMap.get("reader-name"));
        }

        public static EntityResourceInfo loadFromXml(Element element, String xPathParent) {
            return new EntityResourceInfo(element, xPathParent);
        }

        public static EntityResourceInfo loadFromConfig(Map<String, Object> configMap, String xPath) {
            return new EntityResourceInfo(configMap, xPath);
        }

        public String getReaderName() {
            return readerName;
        }

        @Override
        public String getName() {
            return readerName + ":" + getLocation();
        }
    }

    /**
     * An object that models a component's uel methods mapping
     * @see <code>ofbiz-component.xsd</code>
     */
    public static final class UelMappingInfo extends ResourceInfo {
        public static final String ELEMENT_NAME = "uel-mapping";

        private final String name;
        private final String className;

        private UelMappingInfo(Element element, String xPathParent) {
            super(element, xPathParent);
            this.name = element.getAttribute("name");
            this.className = element.getAttribute("class-name");
        }

        private UelMappingInfo(Map<String, Object> configMap, String xPath) {
            super(configMap, xPath);
            String name = asString(configMap.get("name"));
            this.name = !name.isEmpty() ? name : getNameFromXPath(xPath);
            this.className = asString(configMap.get("class-name"));
        }

        public static UelMappingInfo loadFromXml(Element element, String xPathParent) {
            return new UelMappingInfo(element, xPathParent);
        }

        public static UelMappingInfo loadFromConfig(Map<String, Object> configMap, String xPath) {
            return new UelMappingInfo(configMap, xPath);
        }

        public String getClassName() {
            return this.className;
        }

        @Override
        public String getName() {
            return name;
        }

        @Override
        public boolean allowMultipleSources() {
            return true;
        }
    }

    /**
     * An object that models the <code>&lt;cache&gt;</code> element.
     * @see <code>ofbiz-component.xsd</code>
     */
    public static final class CacheInfo extends AbstractConfigElement {
        public static final String ELEMENT_NAME = "cache";

        private final CacheDeclaration declaration;

        private CacheInfo(Element element, String xPathParent) {
            this.declaration = buildDeclaration(element.getAttribute("name"), element.getAttribute("name-prefix"),
                    longAttribute(element.getAttribute("max-size"), "max-size"),
                    longAttribute(element.getAttribute("expire-time"), "expire-time"),
                    booleanAttribute(element.getAttribute("soft-values")),
                    CachePolicy.fromAttribute(element.getAttribute("policy")));
        }

        private CacheInfo(Map<String, Object> configMap, String xPath) {
            this.declaration = buildDeclaration(asString(configMap.get("name")), asString(configMap.get("name-prefix")),
                    longValue(configMap.get("max-size"), "max-size"),
                    longValue(configMap.get("expire-time"), "expire-time"),
                    booleanValue(configMap.get("soft-values")),
                    CachePolicy.fromAttribute(asString(configMap.get("policy"))));
        }

        public static CacheInfo loadFromXml(Element element, String xPathParent) {
            return new CacheInfo(element, xPathParent);
        }

        public static CacheInfo loadFromConfig(Map<String, Object> configMap, String xPath) {
            return new CacheInfo(configMap, xPath);
        }

        private static CacheDeclaration buildDeclaration(String name, String namePrefix, Long maxSize, Long expireTime,
                                                         Boolean softValues, CachePolicy policy) {
            if (name.isEmpty() == namePrefix.isEmpty()) {
                throw new IllegalArgumentException("A <cache> element must have exactly one of the name and name-prefix attributes");
            }
            return new CacheDeclaration(name.isEmpty() ? namePrefix : name, name.isEmpty(), maxSize, expireTime, softValues, policy);
        }

        private static Long longAttribute(String value, String attributeName) {
            if (value.isEmpty()) {
                return null;
            }
            try {
                return Long.valueOf(value.trim());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("The " + attributeName + " of a <cache> element is not a number: "
                        + value, e);
            }
        }

        private static Long longValue(Object value, String attributeName) {
            if (value == null) {
                return null;
            }
            try {
                return Long.valueOf(String.valueOf(value).trim());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("The " + attributeName + " of a <cache> element is not a number: "
                        + value, e);
            }
        }

        private static Boolean booleanAttribute(String value) {
            return value.isEmpty() ? null : Boolean.valueOf(value);
        }

        private static Boolean booleanValue(Object value) {
            return value == null ? null : Boolean.valueOf(String.valueOf(value));
        }

        public CacheDeclaration getDeclaration() {
            return declaration;
        }

        @Override
        public String getName() {
            return declaration.name();
        }

        @Override
        public boolean allowMultipleSources() {
            return false;
        }
    }

    /**
     * An object that models the <code>&lt;keystore&gt;</code> element.
     * @see <code>ofbiz-component.xsd</code>
     */
    public static final class KeystoreInfo extends ResourceInfo {
        public static final String ELEMENT_NAME = "keystore";

        private final String name;
        private final String type;
        private final String password;
        private final boolean isCertStore;
        private final boolean isTrustStore;

        private KeystoreInfo(Element element, String xPathParent) {
            super(element, xPathParent);
            this.name = element.getAttribute("name");
            this.type = element.getAttribute("type");
            this.password = element.getAttribute("password");
            this.isCertStore = "true".equalsIgnoreCase(element.getAttribute("is-certstore"));
            this.isTrustStore = "true".equalsIgnoreCase(element.getAttribute("is-truststore"));
        }

        private KeystoreInfo(Map<String, Object> configMap, String xPath) {
            super(configMap, xPath);
            String name = asString(configMap.get("name"));
            this.name = !name.isEmpty() ? name : getNameFromXPath(xPath);
            this.type = asString(configMap.get("type"));
            this.password = asString(configMap.get("password"));
            this.isCertStore = Boolean.parseBoolean(asString(configMap.get("is-certstore")));
            this.isTrustStore = Boolean.parseBoolean(asString(configMap.get("is-truststore")));
        }

        public static KeystoreInfo loadFromXml(Element element, String xPathParent) {
            return new KeystoreInfo(element, xPathParent);
        }

        public static KeystoreInfo loadFromConfig(Map<String, Object> configMap, String xPath) {
            return new KeystoreInfo(configMap, xPath);
        }

        public KeyStore getKeyStore() {
            ComponentResourceHandler rh = this.createResourceHandler();
            try {
                return KeyStoreUtil.getStore(rh.getURL(), this.getPassword(), this.getType());
            } catch (Exception e) {
                Debug.logWarning(e, MODULE);
            }
            return null;
        }

        public String getName() {
            return name;
        }

        public String getPassword() {
            return password;
        }

        public String getType() {
            return type;
        }

        public boolean isCertStore() {
            return isCertStore;
        }

        public boolean isTrustStore() {
            return isTrustStore;
        }

        @Override
        public boolean allowMultipleSources() {
            return true;
        }
    }

    public abstract static class ResourceInfo extends AbstractConfigElement {
        private ComponentConfig componentConfig;
        private final String loader;
        private final String location;

        ResourceInfo(Element element, String xPathParent) {
            this.loader = element.getAttribute("loader");
            this.location = element.getAttribute("location");
        }

        ResourceInfo(Map<String, Object> configMap, String xPath) {
            this.loader = asString(configMap.get("loader"));
            this.location = asString(configMap.get("location"));
        }

        /**
         * Binds this resource to its component (called after the element has been built from XML or config overload).
         *
         * @param componentConfig the component owning this resource
         */
        void bind(ComponentConfig componentConfig) {
            this.componentConfig = componentConfig;
        }

        /**
         * Create resource handler component resource handler.
         * @return the component resource handler
         */
        public ComponentResourceHandler createResourceHandler() {
            return new ComponentResourceHandler(componentConfig.getGlobalName(), loader, location);
        }

        /**
         * Gets component config.
         * @return the component config
         */
        public ComponentConfig getComponentConfig() {
            return componentConfig;
        }

        /**
         * Gets location.
         * @return the location
         */
        public String getLocation() {
            return location;
        }

        @Override
        public boolean allowMultipleSources() {
            return false;
        }
    }

    /**
     * An object that models the <code>&lt;resource-loader&gt;</code> element.
     * @see <code>ofbiz-component.xsd</code>
     */
    public static final class ResourceLoaderInfo extends AbstractConfigElement {
        public static final String ELEMENT_NAME = "resource-loader";

        private final String name;
        private final String type;
        private final String prependEnv;
        private final String prefix;

        private ResourceLoaderInfo(Element element, String xPathParent) {
            this.name = element.getAttribute("name");
            this.type = element.getAttribute("type");
            this.prependEnv = element.getAttribute("prepend-env");
            this.prefix = element.getAttribute("prefix");
        }

        private ResourceLoaderInfo(Map<String, Object> configMap, String xPath) {
            String name = asString(configMap.get("name"));
            this.name = !name.isEmpty() ? name : getNameFromXPath(xPath);
            this.type = asString(configMap.get("type"));
            this.prependEnv = asString(configMap.get("prepend-env"));
            this.prefix = asString(configMap.get("prefix"));
        }

        public static ResourceLoaderInfo loadFromXml(Element element, String xPathParent) {
            return new ResourceLoaderInfo(element, xPathParent);
        }

        public static ResourceLoaderInfo loadFromConfig(Map<String, Object> configMap, String xPath) {
            return new ResourceLoaderInfo(configMap, xPath);
        }

        @Override
        public String getName() {
            return name;
        }
    }

    /**
     * An object that models the <code>&lt;service-resource&gt;</code> element.
     * @see <code>ofbiz-component.xsd</code>
     */
    public static final class ServiceResourceInfo extends ResourceInfo {
        public static final String ELEMENT_NAME = "service-resource";

        private final String type;

        private ServiceResourceInfo(Element element, String xPathParent) {
            super(element, xPathParent);
            this.type = element.getAttribute("type");
        }

        private ServiceResourceInfo(Map<String, Object> configMap, String xPath) {
            super(configMap, xPath);
            this.type = asString(configMap.get("type"));
        }

        public static ServiceResourceInfo loadFromXml(Element element, String xPathParent) {
            return new ServiceResourceInfo(element, xPathParent);
        }

        public static ServiceResourceInfo loadFromConfig(Map<String, Object> configMap, String xPath) {
            return new ServiceResourceInfo(configMap, xPath);
        }

        public String getType() {
            return type;
        }

        @Override
        public String getName() {
            return type + ":" + getLocation();
        }
    }

    /**
     * An object that models the <code>&lt;test-suite&gt;</code> element.
     * @see <code>ofbiz-component.xsd</code>
     */
    public static final class TestSuiteInfo extends ResourceInfo {
        public static final String ELEMENT_NAME = "test-suite";

        private TestSuiteInfo(Element element, String xPathParent) {
            super(element, xPathParent);
        }

        private TestSuiteInfo(Map<String, Object> configMap, String xPath) {
            super(configMap, xPath);
        }

        public static TestSuiteInfo loadFromXml(Element element, String xPathParent) {
            return new TestSuiteInfo(element, xPathParent);
        }

        public static TestSuiteInfo loadFromConfig(Map<String, Object> configMap, String xPath) {
            return new TestSuiteInfo(configMap, xPath);
        }

        @Override
        public String getName() {
            return getLocation();
        }
    }

    /**
     * An object that models the <code>&lt;webapp&gt;</code> element.
     * @see <code>ofbiz-component.xsd</code>
     */
    public static final class WebappInfo {
        private final ComponentConfig componentConfig;
        private final List<String> virtualHosts;
        private final Map<String, String> initParameters;
        private final String name;
        private final String title;
        private final String description;
        private final String menuName;
        private final String appShortcutScreen;
        private final String server;
        private final String mountPoint;
        private final String contextRoot;
        private final String location;
        private final String[] basePermission;
        private final String position;
        private final boolean privileged;
        // CatalinaContainer modifies this field.
        private volatile boolean appBarDisplay;
        private final String accessPermission;
        private final boolean useAutologinCookie;

        public String getLocation() {
            return location;
        }

        public String getMenuName() {
            return menuName;
        }

        public String getPosition() {
            return position;
        }

        public ComponentConfig getComponentConfig() {
            return componentConfig;
        }

        public String getServer() {
            return server;
        }

        public boolean isPrivileged() {
            return privileged;
        }

        /**
         * Instantiates a webapp information from a {@link WebappInfo.Builder builder} object.
         * This allows instantiating webapp information without an XML entity object,
         * which is useful for example when writing unit tests.
         * @param b the webapp information builder
         */
        private WebappInfo(Builder b) {
            this.componentConfig = b.componentConfig;
            this.virtualHosts = b.virtualHosts;
            this.initParameters = b.initParameters;
            this.name = b.name;
            this.title = b.title;
            this.description = b.description;
            this.menuName = b.menuName;
            this.appShortcutScreen = b.appShortcutScreen;
            this.server = b.server;
            this.mountPoint = b.mountPoint;
            this.contextRoot = b.contextRoot;
            this.location = b.location;
            this.basePermission = b.basePermissions;
            this.position = b.position;
            this.privileged = b.privileged;
            this.appBarDisplay = b.appBarDisplay;
            this.accessPermission = b.accessPermission;
            this.useAutologinCookie = b.useAutologinCookie;
        }

        /**
         * Builder for webapp information.
         */
        public static class Builder {
            private ComponentConfig componentConfig;
            private List<String> virtualHosts;
            private Map<String, String> initParameters;
            private String name;
            private String title;
            private String description;
            private String menuName;
            private String appShortcutScreen;
            private String server;
            private String mountPoint = "";
            private String contextRoot;
            private String location;
            private String[] basePermissions;
            private String position;
            private boolean privileged = false;
            private boolean appBarDisplay = true;
            private String accessPermission;
            private boolean useAutologinCookie;

            /**
             * Component config builder.
             * @param componentConfig the component config
             * @return the builder
             */
            public Builder componentConfig(ComponentConfig componentConfig) {
                this.componentConfig = componentConfig;
                return this;
            }

            /**
             * Virtual hosts builder.
             * @param virtualHosts the virtual hosts
             * @return the builder
             */
            public Builder virtualHosts(List<String> virtualHosts) {
                this.virtualHosts = virtualHosts;
                return this;
            }

            /**
             * Init parameters builder.
             * @param initParameters the init parameters
             * @return the builder
             */
            public Builder initParameters(Map<String, String> initParameters) {
                this.initParameters = initParameters;
                return this;
            }

            /**
             * Name builder.
             * @param name the name
             * @return the builder
             */
            public Builder name(String name) {
                this.name = name;
                return this;
            }

            /**
             * Title builder.
             * @param title the title
             * @return the builder
             */
            public Builder title(String title) {
                this.title = title;
                return this;
            }

            /**
             * Description builder.
             * @param description the description
             * @return the builder
             */
            public Builder description(String description) {
                this.description = description;
                return this;
            }

            /**
             * Menu name builder.
             * @param menuName the menu name
             * @return the builder
             */
            public Builder menuName(String menuName) {
                this.menuName = menuName;
                return this;
            }

            /**
             * Server builder.
             * @param appShortcutScreen the shortscreen to use
             * @return the builder
             */
            public Builder appShortcutScreen(String appShortcutScreen) {
                this.appShortcutScreen = appShortcutScreen;
                return this;
            }

            /**
             * Server builder.
             * @param server the server
             * @return the builder
             */
            public Builder server(String server) {
                this.server = server;
                return this;
            }

            /**
             * Mount point builder.
             * @param mountPoint the mount point
             * @return the builder
             */
            public Builder mountPoint(String mountPoint) {
                this.mountPoint = mountPoint;
                return this;
            }

            /**
             * Context root builder.
             * @param contextRoot the context root
             * @return the builder
             */
            public Builder contextRoot(String contextRoot) {
                this.contextRoot = contextRoot;
                return this;
            }

            /**
             * Location builder.
             * @param location the location
             * @return the builder
             */
            public Builder location(String location) {
                this.location = location;
                return this;
            }

            /**
             * Base permissions builder.
             * @param basePermissions the base permissions
             * @return the builder
             */
            public Builder basePermissions(String[] basePermissions) {
                this.basePermissions = basePermissions;
                return this;
            }

            /**
             * Position builder.
             * @param position the position
             * @return the builder
             */
            public Builder position(String position) {
                this.position = position;
                return this;
            }

            /**
             * Privileged builder.
             * @param privileged the privileged
             * @return the builder
             */
            public Builder privileged(boolean privileged) {
                this.privileged = privileged;
                return this;
            }

            /**
             * App bar display builder.
             * @param appBarDisplay the app bar display
             * @return the builder
             */
            public Builder appBarDisplay(boolean appBarDisplay) {
                this.appBarDisplay = appBarDisplay;
                return this;
            }

            /**
             * Access permission builder.
             * @param accessPermission the access permission
             * @return the builder
             */
            public Builder accessPermission(String accessPermission) {
                this.accessPermission = accessPermission;
                return this;
            }

            /**
             * Use autologin cookie builder.
             * @param useAutologinCookie the use autologin cookie
             * @return the builder
             */
            public Builder useAutologinCookie(boolean useAutologinCookie) {
                this.useAutologinCookie = useAutologinCookie;
                return this;
            }

            /**
             * Create webapp info.
             * @return the webapp info
             */
            public WebappInfo create() {
                return new WebappInfo(this);
            }
        }

        private WebappInfo(ComponentConfig componentConfig, Element element) {
            this.componentConfig = componentConfig;
            this.name = element.getAttribute("name");
            String title = element.getAttribute("title");
            if (title.isEmpty()) {
                // default title is name w/ upper-cased first letter
                title = Character.toUpperCase(name.charAt(0)) + name.substring(1).toLowerCase();
            }
            this.title = title;
            String description = element.getAttribute("description");
            if (description.isEmpty()) {
                description = this.title;
            }
            this.description = description;
            this.server = element.getAttribute("server");
            String mountPoint = element.getAttribute("mount-point");
            // check the mount point and make sure it is properly formatted
            if (!mountPoint.isEmpty()) {
                if (!mountPoint.startsWith("/")) {
                    mountPoint = "/" + mountPoint;
                }
                if (!mountPoint.endsWith("/*")) {
                    if (!mountPoint.endsWith("/")) {
                        mountPoint = mountPoint + "/";
                    }
                    mountPoint = mountPoint + "*";
                }
            }
            this.mountPoint = mountPoint;
            if (this.mountPoint.endsWith("/*")) {
                this.contextRoot = this.mountPoint.substring(0, this.mountPoint.length() - 2);
            } else {
                this.contextRoot = this.mountPoint;
            }
            this.location = element.getAttribute("location");
            this.appBarDisplay = !"false".equals(element.getAttribute("app-bar-display"));
            this.privileged = !"false".equals(element.getAttribute("privileged"));
            this.accessPermission = element.getAttribute("access-permission");
            this.useAutologinCookie = !"false".equals(element.getAttribute("use-autologin-cookie"));
            String basePermStr = element.getAttribute("base-permission");
            if (!basePermStr.isEmpty()) {
                this.basePermission = basePermStr.split(",");
            } else {
                // default base permission is NONE
                this.basePermission = new String[] {"NONE" };
            }
            // trim the permissions (remove spaces)
            for (int i = 0; i < this.basePermission.length; i++) {
                this.basePermission[i] = StringUtil.removeSpaces(this.basePermission[i]);
            }
            String menuNameStr = element.getAttribute("menu-name");
            if (UtilValidate.isNotEmpty(menuNameStr)) {
                this.menuName = menuNameStr;
            } else {
                this.menuName = "main";
            }
            this.appShortcutScreen = element.getAttribute("app-shortcut-screen");
            this.position = element.getAttribute("position");
            // load the virtual hosts
            List<? extends Element> virtHostList = UtilXml.childElementList(element, "virtual-host");
            if (!virtHostList.isEmpty()) {
                List<String> virtualHosts = new ArrayList<>(virtHostList.size());
                for (Element e : virtHostList) {
                    virtualHosts.add(e.getAttribute("host-name"));
                }
                this.virtualHosts = Collections.unmodifiableList(virtualHosts);
            } else {
                this.virtualHosts = Collections.emptyList();
            }
            // load the init parameters
            List<? extends Element> initParamList = UtilXml.childElementList(element, "init-param");
            if (!initParamList.isEmpty()) {
                Map<String, String> initParameters = new LinkedHashMap<>();
                for (Element e : initParamList) {
                    initParameters.put(e.getAttribute("name"), e.getAttribute("value"));
                }
                this.initParameters = Collections.unmodifiableMap(initParameters);
            } else {
                this.initParameters = Collections.emptyMap();
            }
        }

        public synchronized boolean getAppBarDisplay() {
            return this.appBarDisplay;
        }

        public String getAccessPermission() {
            return this.accessPermission;
        }

        public String[] getBasePermission() {
            return this.basePermission.clone();
        }

        public String getContextRoot() {
            return contextRoot;
        }

        public String getDescription() {
            return description;
        }

        public Map<String, String> getInitParameters() {
            return initParameters;
        }

        public Path location() {
            return componentConfig.rootLocation().resolve(location);
        }

        public String getName() {
            return name;
        }

        public String getAppShortcutScreen() {
            return appShortcutScreen;
        }

        public String getMountPoint() {
            return mountPoint;
        }

        public String getTitle() {
            return title;
        }

        public List<String> getVirtualHosts() {
            return virtualHosts;
        }

        public boolean isAutologinCookieUsed() {
            return useAutologinCookie;
        }

        public synchronized void setAppBarDisplay(boolean appBarDisplay) {
            this.appBarDisplay = appBarDisplay;
        }
    }
}
