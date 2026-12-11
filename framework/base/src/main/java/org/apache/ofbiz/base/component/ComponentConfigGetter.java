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
 */
package org.apache.ofbiz.base.component;

import org.apache.ofbiz.base.config.AbstractXmlConfigGetter;
import org.apache.ofbiz.base.lang.ThreadSafe;

/**
 * Config getter for the {@code ofbiz-component.xml} file of a single component.
 *
 * <p>Unlike entityengine or serviceengine, there is one {@code ofbiz-component.xml} file per component, read from
 * the component root location on the file system. Each component file is registered in the configuration system
 * under the logical resource name {@code ofbiz-component.<componentName>.xml} (see
 * {@link #resourceNameFor(String)}), so that it can be overloaded through the HOCON config overload mechanism under
 * the path {@code ofbiz-component.<componentName>.ofbiz-component...}.
 *
 * <p>Example of HOCON overload of the {@code base} component (named elements such as {@code resource-loader} are
 * merged by name, list elements such as {@code classpath} replace the XML list):
 * <pre>{@code
 * "ofbiz-component.base": {
 *   "ofbiz-component": {
 *     "enabled": "true",
 *     "depends-on": [ { "component-name": "common" } ],
 *     "classpath": [ { "type": "dir", "location": "config" } ],
 *     "resource-loader": { "main": { "name": "main", "type": "component" } },
 *     "entity-resource": [ { "type": "model", "reader-name": "main", "loader": "main",
 *                           "location": "entitydef/entitymodel.xml" } ],
 *     "cache": [ { "name": "default", "policy": "local" } ]
 *   }
 * }
 * }</pre>
 *
 * <p>A whole component can also be declared only through the HOCON overload, without any XML file, using the
 * virtual {@code ofbiz-components.xml} resource (see
 * {@link ComponentLoaderConfig.ComponentListGetter}):
 * <pre>{@code
 * "ofbiz-components": { "ofbiz-components": { "component": [
 *   { "name": "myplugin", "root-location": "/opt/ofbiz/plugins/myplugin" }
 * ] } },
 * "ofbiz-component.myplugin": { "ofbiz-component": { "name": "myplugin", ... } }
 * }</pre>
 */
@ThreadSafe
public final class ComponentConfigGetter extends AbstractXmlConfigGetter {

    /** The xPath of the root element of an {@code ofbiz-component.xml} file. */
    public static final String ROOT_X_PATH = "/ofbiz-component";

    private final String resourceName;

    public ComponentConfigGetter(String resourceName) {
        super(resourceName, ROOT_X_PATH);
        this.resourceName = resourceName;
    }

    /**
     * Returns the logical resource name under which the {@code ofbiz-component.xml} file of the given component is
     * registered in the configuration system.
     *
     * @param componentName the name of the component (the {@code name} attribute of {@code <ofbiz-component>})
     * @return the logical resource name, e.g. {@code ofbiz-component.base.xml}
     */
    public static String resourceNameFor(String componentName) {
        return "ofbiz-component." + componentName + ".xml";
    }

    /**
     * Returns the getter for the given component. A new instance is created on each call so that it always uses the
     * current {@code ConfigurationFactory} instance.
     *
     * @param componentName the name of the component
     * @return the config getter for this component's {@code ofbiz-component.xml}
     */
    public static ComponentConfigGetter forComponent(String componentName) {
        return new ComponentConfigGetter(resourceNameFor(componentName));
    }

    /**
     * Returns the logical resource name this getter reads.
     *
     * @return the resource name, e.g. {@code ofbiz-component.base.xml}
     */
    public String getResourceName() {
        return resourceName;
    }
}
