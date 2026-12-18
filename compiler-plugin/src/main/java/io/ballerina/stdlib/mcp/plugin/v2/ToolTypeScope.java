/*
 * Copyright (c) 2025, WSO2 LLC. (http://www.wso2.com).
 *
 * WSO2 LLC. licenses this file to you under the Apache License,
 * Version 2.0 (the "License"); you may not use this file except
 * in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied. See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */

package io.ballerina.stdlib.mcp.plugin.v2;

import io.ballerina.compiler.api.SemanticModel;
import io.ballerina.compiler.api.symbols.ArrayTypeSymbol;
import io.ballerina.compiler.api.symbols.FunctionSymbol;
import io.ballerina.compiler.api.symbols.IntersectionTypeSymbol;
import io.ballerina.compiler.api.symbols.MapTypeSymbol;
import io.ballerina.compiler.api.symbols.ModuleSymbol;
import io.ballerina.compiler.api.symbols.ParameterSymbol;
import io.ballerina.compiler.api.symbols.RecordFieldSymbol;
import io.ballerina.compiler.api.symbols.RecordTypeSymbol;
import io.ballerina.compiler.api.symbols.Symbol;
import io.ballerina.compiler.api.symbols.TableTypeSymbol;
import io.ballerina.compiler.api.symbols.TupleTypeSymbol;
import io.ballerina.compiler.api.symbols.TypeDefinitionSymbol;
import io.ballerina.compiler.api.symbols.TypeReferenceTypeSymbol;
import io.ballerina.compiler.api.symbols.TypeSymbol;
import io.ballerina.compiler.api.symbols.UnionTypeSymbol;
import io.ballerina.compiler.syntax.tree.FunctionDefinitionNode;
import io.ballerina.lib.jsonschema.plugin.DocCommentScope;
import io.ballerina.projects.Document;
import io.ballerina.projects.Package;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static io.ballerina.stdlib.mcp.plugin.endpointyaml.generator.EndpointYamlGenerator.unescapeIdentifier;

/**
 * The types and tools whose doc comments go into {@code @jsonschema} annotations: the named types of this package
 * that a tool's arguments or results reach, and the tools themselves (for records written inline).
 */
public final class ToolTypeScope implements DocCommentScope {
    // Module name -> unescaped type names.
    private final Map<String, Set<String>> types = new ConcurrentHashMap<>();

    void addTool(Package currentPackage, FunctionSymbol tool) {
        for (ParameterSymbol parameter : tool.typeDescriptor().params().orElse(List.of())) {
            if (!SchemaUtils.isInjectedParameter(parameter)) {
                collect(parameter.typeDescriptor(), currentPackage);
            }
        }
        tool.typeDescriptor().returnTypeDescriptor().ifPresent(type -> collect(type, currentPackage));
    }

    @Override
    public boolean includesType(Document document, String typeName) {
        return types.getOrDefault(document.module().moduleName().toString(), Set.of()).contains(typeName);
    }

    @Override
    public boolean includesFunction(Document document, FunctionDefinitionNode function) {
        // The preceding modifier has already added @Tool to basic service methods. Use the current
        // declaration because rewriting changes source positions and unrelated methods can share a name.
        SemanticModel model = document.module().getCompilation().getSemanticModel();
        return Utils.getToolAnnotationNode(model, function).isPresent()
                && (Utils.isMcpServiceFunction(model, function)
                || RemoteFunctionAnalysisTask.isDynamicBasicService(function, document, model));
    }

    // Mirrors the run-time schema generator's walk; a type it reaches but this misses loses its descriptions.
    private void collect(TypeSymbol type, Package currentPackage) {
        if (type instanceof TypeReferenceTypeSymbol reference) {
            Symbol definition = reference.definition();
            // Dependencies are already compiled. Only descend into a local definition on its first visit.
            if (!(definition instanceof TypeDefinitionSymbol) || definition.getName().isEmpty()
                    || definition.getModule().isEmpty() || !inPackage(definition.getModule().get(), currentPackage)) {
                return;
            }
            String moduleName = definition.getModule().get().id().moduleName();
            if (!types.computeIfAbsent(moduleName, module -> ConcurrentHashMap.newKeySet())
                    .add(unescapeIdentifier(definition.getName().get()))) {
                return;
            }
            collect(reference.typeDescriptor(), currentPackage);
        } else if (type instanceof RecordTypeSymbol record) {
            record.typeInclusions().forEach(included -> collect(included, currentPackage));
            for (RecordFieldSymbol field : record.fieldDescriptors().values()) {
                collect(field.typeDescriptor(), currentPackage);
            }
            record.restTypeDescriptor().ifPresent(rest -> collect(rest, currentPackage));
        } else if (type instanceof UnionTypeSymbol union) {
            union.memberTypeDescriptors().forEach(member -> collect(member, currentPackage));
        } else if (type instanceof IntersectionTypeSymbol intersection) {
            intersection.memberTypeDescriptors().forEach(member -> collect(member, currentPackage));
        } else if (type instanceof ArrayTypeSymbol array) {
            collect(array.memberTypeDescriptor(), currentPackage);
        } else if (type instanceof MapTypeSymbol map) {
            collect(map.typeParam(), currentPackage);
        } else if (type instanceof TableTypeSymbol table) {
            collect(table.rowTypeParameter(), currentPackage);
        } else if (type instanceof TupleTypeSymbol tuple) {
            tuple.memberTypeDescriptors().forEach(member -> collect(member, currentPackage));
            tuple.restTypeDescriptor().ifPresent(rest -> collect(rest, currentPackage));
        }
    }

    private static boolean inPackage(ModuleSymbol module, Package currentPackage) {
        return module.id().orgName().equals(currentPackage.packageOrg().value())
                && module.id().packageName().equals(currentPackage.packageName().value());
    }
}
