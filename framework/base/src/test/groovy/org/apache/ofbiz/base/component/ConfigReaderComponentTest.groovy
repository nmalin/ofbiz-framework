/*******************************************************************************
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
package org.apache.ofbiz.base.component

import static org.mockito.Mockito.any

import com.typesafe.config.Config
import com.typesafe.config.ConfigFactory
import org.apache.ofbiz.base.config.ConfigurationFactory
import org.apache.ofbiz.base.config.ConfigurationInterface
import org.apache.ofbiz.base.config.XmlConfigurationReader
import org.apache.ofbiz.base.config.XmlFileReader
import org.apache.ofbiz.base.start.Start
import org.apache.ofbiz.base.util.UtilXml
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockito.MockedStatic
import org.mockito.Mockito
import org.w3c.dom.Element

import java.nio.file.Files
import java.nio.file.Path

class ConfigReaderComponentTest {

    private MockedStatic<ConfigFactory> mockConfig
    private MockedStatic<XmlFileReader> mockXmlReader
    private MockedStatic<Start> mockStart

    @TempDir
    private Path tempDir

    @AfterEach
    void closeMock() {
        mockConfig?.close()
        mockXmlReader?.close()
        mockStart?.close()
    }

    @Test
    void testComponentReadFromXmlOnly() {
        initConfig('', false)
        mockComponentXml(componentXml('test-comp'))
        Path dir = prepareComponentDir('test-comp')

        ComponentConfig cc = ComponentConfig.getComponentConfig(null, dir.toString())

        assert cc.getComponentName() == 'test-comp'
        assert cc.getGlobalName() == 'test-comp'
        assert cc.enabled()
        assert cc.getDependsOn() == ['base']
        assert cc.getResourceLoaderInfos().keySet() == ['main'] as Set
        assert cc.getClasspathInfos().size() == 1
        assert cc.getClasspathInfos()[0].location() == dir.resolve('config')
        assert cc.getEntityResourceInfos().size() == 1
        assert cc.getEntityResourceInfos()[0].getLocation() == 'entitydef/entitymodel.xml'
        assert cc.getServiceResourceInfos().size() == 1
        assert cc.getUelMappings()*.getName() == ['test-comp-uel']
        assert cc.getCacheInfos()*.getDeclaration()*.name() == ['test-comp-cache']
    }

    @Test
    void testOverloadRootAttributeEnabled() {
        initConfig('''{
            "ofbiz-component.test-disabled": {
                "ofbiz-component": { "enabled": "false" }
            }
        }''', true)
        mockComponentXml(componentXml('test-disabled'))
        Path dir = prepareComponentDir('test-disabled')

        ComponentConfig cc = ComponentConfig.getComponentConfig(null, dir.toString())

        assert !cc.enabled()
        assert cc.getComponentName() == 'test-disabled'
    }

    @Test
    void testOverloadRootAttributesAndLists() {
        initConfig('''{
            "ofbiz-component.test-ovr": {
                "ofbiz-component": {
                    "depends-on": [ { "component-name": "entity" } ],
                    "classpath": [ { "type": "dir", "location": "config" } ],
                    "entity-resource": [
                        { "type": "model", "reader-name": "main", "loader": "main", "location": "entitydef/over.xml" }
                    ]
                }
            }
        }''', true)
        mockComponentXml(componentXml('test-ovr'))
        Path dir = prepareComponentDir('test-ovr')

        ComponentConfig cc = ComponentConfig.getComponentConfig(null, dir.toString())

        // lists are replaced by the HOCON lists
        assert cc.getDependsOn() == ['entity']
        assert cc.getClasspathInfos().size() == 1
        assert cc.getEntityResourceInfos().size() == 1
        assert cc.getEntityResourceInfos()[0].getLocation() == 'entitydef/over.xml'
        // elements absent from the HOCON keep their XML values
        assert cc.getResourceLoaderInfos().keySet() == ['main'] as Set
        assert cc.getUelMappings()*.getName() == ['test-ovr-uel']
    }

    @Test
    void testOverloadMergeNamedElements() {
        initConfig('''{
            "ofbiz-component.test-merge": {
                "ofbiz-component": {
                    "resource-loader": {
                        "extra": { "name": "extra", "type": "file", "prefix": "file:" }
                    },
                    "uel-mapping": {
                        "extra-uel": { "name": "extra-uel", "class-name": "com.example.ExtraUel" }
                    },
                    "cache": [ { "name": "test-merge-hocon-cache", "max-size": 100, "policy": "invalidate" } ]
                }
            }
        }''', true)
        mockComponentXml(componentXml('test-merge'))
        Path dir = prepareComponentDir('test-merge')

        ComponentConfig cc = ComponentConfig.getComponentConfig(null, dir.toString())

        // named elements are merged: XML entries are kept, HOCON entries are added
        assert cc.getResourceLoaderInfos().keySet() == ['main', 'extra'] as Set
        assert cc.getUelMappings()*.getName().sort() == ['extra-uel', 'test-merge-uel']
        assert cc.getUelMappings().find { it.getName() == 'extra-uel' }.getClassName() == 'com.example.ExtraUel'
        // cache is a list: the HOCON list replaces the XML list
        assert cc.getCacheInfos()*.getDeclaration()*.name() == ['test-merge-hocon-cache']
    }

    @Test
    void testComponentDefinedOnlyInHocon() {
        Path dir = prepareComponentDir('hocon-only', false) // no ofbiz-component.xml on purpose
        String rootLocation = dir.toString().replace('\\', '/')
        initConfig("""
        {
            "ofbiz-components": { "ofbiz-components": { "component": [
                { "name": "hoconcomp", "root-location": "$rootLocation" }
            ] } },
            "ofbiz-component.hoconcomp": { "ofbiz-component": {
                "name": "hoconcomp",
                "enabled": "true",
                "classpath": [ { "type": "dir", "location": "config" } ],
                "resource-loader": { "main": { "name": "main", "type": "component" } }
            } }
        }
        """.stripIndent(), true)
        ConfigurationFactory.getInstance().registerResourceReader(ComponentLoaderConfig.COMPONENTS_LIST_XML_FILENAME,
                XmlConfigurationReader.empty('ofbiz-components'))

        // the virtual component list resource only holds HOCON entries
        List<ComponentLoaderConfig.ComponentDefInfo> defs = new ComponentLoaderConfig.ComponentListGetter()
                .getSubElementsAsListEntries(ComponentLoaderConfig.ComponentListGetter.ROOT_X_PATH, null,
                        ComponentLoaderConfig.ComponentDefInfo)
        assert defs.size() == 1
        assert defs[0].getName() == 'hoconcomp'
        assert defs[0].getRootLocation() == rootLocation
        assert defs[0].isEnabled()

        // the component itself is built only from the HOCON overload (no XML file)
        ComponentConfig cc = ComponentConfig.getComponentConfig('hoconcomp', dir.toString())
        assert cc.getComponentName() == 'hoconcomp'
        assert cc.enabled()
        assert cc.getClasspathInfos().size() == 1
        assert cc.getClasspathInfos()[0].location() == dir.resolve('config')
        assert cc.getResourceLoaderInfos().keySet() == ['main'] as Set
    }

    private String componentXml(String compName) {
        return """<ofbiz-component name="$compName">
    <depends-on component-name="base"/>
    <resource-loader name="main" type="component"/>
    <classpath type="dir" location="config"/>
    <entity-resource type="model" reader-name="main" loader="main" location="entitydef/entitymodel.xml"/>
    <service-resource type="service" loader="main" location="servicedef/services.xml"/>
    <uel-mapping name="$compName-uel" class-name="org.apache.ofbiz.base.util.string.uel.MathUel"/>
    <cache name="$compName-cache" policy="local"/>
</ofbiz-component>"""
    }

    private void mockStartConfig(boolean override) {
        mockStart = Mockito.mockStatic(Start)
        Start startInstance = Mockito.mock(Start)
        org.apache.ofbiz.base.start.Config config = Mockito.mock(org.apache.ofbiz.base.start.Config)
        Mockito.when(config.isConfigOverloadEnable()).thenReturn(override)
        Mockito.when(startInstance.getConfig()).thenReturn(config)
        mockStart.when(Start::getInstance).thenReturn(startInstance)
    }

    private void mockHoconConfig(String hoconContent) {
        Config mockedConfig = hoconContent ? ConfigFactory.parseString(hoconContent) : ConfigFactory.empty()
        mockConfig = Mockito.mockStatic(ConfigFactory)
        mockConfig.when(ConfigFactory.load((String) any())).thenReturn(mockedConfig)
        mockConfig.when(ConfigFactory::load).thenReturn(mockedConfig)
        mockConfig.when(ConfigFactory::empty).thenReturn(mockedConfig)
        mockConfig.when(ConfigFactory.parseFile((File) any())).thenReturn(mockedConfig)
    }

    private void mockComponentXml(String xmlContent) {
        Element element = UtilXml.readXmlDocument(xmlContent, false).getDocumentElement()
        mockXmlReader = Mockito.mockStatic(XmlFileReader)
        mockXmlReader.when(() -> XmlFileReader.readUrl((URL) any())).thenReturn(element)
    }

    private ConfigurationInterface initConfig(String hoconContent, boolean override) {
        mockStartConfig(override)
        mockHoconConfig(hoconContent)
        ConfigurationInterface configuration = ConfigurationFactory.resetAndGet()
        configuration.clearCache()
        return configuration
    }

    /**
     * Creates a real component directory on the file system (so that UtilURL.fromFilename finds the
     * ofbiz-component.xml file) with a config directory usable as classpath.
     */
    private Path prepareComponentDir(String compName, boolean withXmlFile = true) {
        Path dir = tempDir.resolve(compName)
        Files.createDirectories(dir.resolve('config'))
        if (withXmlFile) {
            Files.writeString(dir.resolve(ComponentConfig.OFBIZ_COMPONENT_XML_FILENAME),
                    "<ofbiz-component name=\"$compName\"/>")
        }
        return dir
    }

}
