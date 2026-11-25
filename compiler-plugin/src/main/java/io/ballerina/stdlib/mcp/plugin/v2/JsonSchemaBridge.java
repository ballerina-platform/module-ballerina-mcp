/*
 * Copyright (c) 2026, WSO2 LLC. (http://www.wso2.com).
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

import io.ballerina.compiler.api.symbols.FunctionSymbol;
import io.ballerina.compiler.api.symbols.ParameterKind;
import io.ballerina.compiler.api.symbols.ParameterSymbol;
import io.ballerina.compiler.api.symbols.Symbol;
import io.ballerina.compiler.api.symbols.TypeDefinitionSymbol;
import io.ballerina.compiler.api.symbols.TypeDescKind;
import io.ballerina.compiler.api.symbols.TypeReferenceTypeSymbol;
import io.ballerina.compiler.api.symbols.TypeSymbol;
import io.ballerina.compiler.api.symbols.UnionTypeSymbol;
import io.ballerina.compiler.syntax.tree.DefaultableParameterNode;
import io.ballerina.compiler.syntax.tree.FunctionDefinitionNode;
import io.ballerina.compiler.syntax.tree.Node;
import io.ballerina.compiler.syntax.tree.OptionalTypeDescriptorNode;
import io.ballerina.compiler.syntax.tree.ParameterNode;
import io.ballerina.compiler.syntax.tree.ParenthesisedTypeDescriptorNode;
import io.ballerina.compiler.syntax.tree.RequiredParameterNode;
import io.ballerina.compiler.syntax.tree.ReturnTypeDescriptorNode;
import io.ballerina.compiler.syntax.tree.SyntaxKind;
import io.ballerina.compiler.syntax.tree.UnionTypeDescriptorNode;
import io.ballerina.projects.plugins.SyntaxNodeAnalysisContext;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.StringJoiner;
import java.util.stream.Collectors;

import static io.ballerina.stdlib.mcp.plugin.endpointyaml.generator.EndpointYamlGenerator.unescapeIdentifier;
import static io.ballerina.stdlib.mcp.plugin.v2.SchemaUtils.toBallerinaString;

/**
 * Generates tool schemas with {@code ballerina/jsonschema} at run time instead of at compile time.
 *
 * <p>A type descriptor can't be an expression, so the arguments (and the successful return type) of a tool are
 * declared as module-level types, and the tool annotation asks {@code mcp} to generate their schemas.</p>
 */
final class JsonSchemaBridge {
    /** Replaced by the document's prefix of the {@code mcp.v2} module when the annotation is written. */
    static final String MODULE_PREFIX_PLACEHOLDER = "__MCP_V2_PREFIX__";

    private JsonSchemaBridge() {
    }

    static Optional<String> inputSchema(FunctionSymbol function, List<ParameterSymbol> parameters,
                                        SyntaxNodeAnalysisContext context, ModifierContext modifierContext) {
        if (!(context.node() instanceof FunctionDefinitionNode functionNode)) {
            return Optional.empty();
        }
        Map<String, Node> typeNodes = new HashMap<>();
        for (ParameterNode parameter : functionNode.functionSignature().parameters()) {
            if (parameter instanceof RequiredParameterNode required && required.paramName().isPresent()) {
                typeNodes.put(required.paramName().get().text(), required.typeName());
            } else if (parameter instanceof DefaultableParameterNode defaultable
                    && defaultable.paramName().isPresent()) {
                typeNodes.put(defaultable.paramName().get().text(), defaultable.typeName());
            } else {
                // Included record and rest parameters are left to the compile-time generator.
                return Optional.empty();
            }
        }
        StringJoiner fields = new StringJoiner(" ");
        Map<String, String> descriptions = new LinkedHashMap<>();
        Map<String, String> headers = new LinkedHashMap<>();
        for (ParameterSymbol parameter : parameters) {
            String sourceName = parameter.getName().orElseThrow();
            Node typeNode = typeNodes.get(sourceName);
            if (typeNode == null) {
                return Optional.empty();
            }
            String optional = parameter.paramKind() == ParameterKind.DEFAULTABLE ? "?" : "";
            fields.add(typeNode.toSourceCode().strip() + " " + sourceName + optional + ";");
            String name = unescapeIdentifier(sourceName);
            String description = Utils.getParameterDescription(function, sourceName);
            if (description != null) {
                descriptions.put(name, description);
            }
            Utils.getMcpArgumentHeaderName(parameter).ifPresent(header -> headers.put(name, header));
        }
        String typeName = modifierContext.addGeneratedType(functionNode, "Args",
                "record {| " + fields + " |}");
        return Optional.of(MODULE_PREFIX_PLACEHOLDER + ":__toolInputSchema(" + typeName + ", "
                + toMappingLiteral(descriptions) + ", " + toMappingLiteral(headers) + ")");
    }

    /**
     * Returns the output schema expression, nil when there's no output to describe, or empty when the successful
     * part of the return type can't be written as source (e.g. a named union that includes {@code error}).
     */
    static Optional<String> outputSchema(SyntaxNodeAnalysisContext context, ModifierContext modifierContext) {
        if (!(context.node() instanceof FunctionDefinitionNode functionNode)) {
            return Optional.empty();
        }
        Optional<ReturnTypeDescriptorNode> returnType = functionNode.functionSignature().returnTypeDesc();
        if (returnType.isEmpty()) {
            return Optional.of(RemoteFunctionAnalysisTask.NIL_EXPRESSION);
        }
        List<String> members = new ArrayList<>();
        boolean[] nil = {false};
        if (!collectSuccessful(returnType.get().type(), context, members, nil)) {
            return Optional.empty();
        }
        if (members.isEmpty()) {
            return Optional.of(RemoteFunctionAnalysisTask.NIL_EXPRESSION);
        }
        if (nil[0]) {
            members.add("()");
        }
        String typeName = modifierContext.addGeneratedType(functionNode, "Output",
                members.stream().map(member -> "(" + member + ")").collect(Collectors.joining("|")));
        return Optional.of(MODULE_PREFIX_PLACEHOLDER + ":__toolOutputSchema(" + typeName + ")");
    }

    private static boolean collectSuccessful(Node node, SyntaxNodeAnalysisContext context, List<String> members,
                                             boolean[] nil) {
        if (node instanceof UnionTypeDescriptorNode union) {
            return collectSuccessful(union.leftTypeDesc(), context, members, nil)
                    && collectSuccessful(union.rightTypeDesc(), context, members, nil);
        }
        if (node instanceof ParenthesisedTypeDescriptorNode parenthesised) {
            return collectSuccessful(parenthesised.typedesc(), context, members, nil);
        }
        if (node instanceof OptionalTypeDescriptorNode optional) {
            nil[0] = true;
            return collectSuccessful(optional.typeDescriptor(), context, members, nil);
        }
        if (node.kind() == SyntaxKind.NIL_TYPE_DESC) {
            nil[0] = true;
            return true;
        }
        if (node.kind() == SyntaxKind.ERROR_TYPE_DESC) {
            return true;
        }
        TypeSymbol type = typeOf(node, context);
        if (type != null) {
            if (Utils.isInputRequiredResultType(type) || isError(type)) {
                return true;
            }
            if (containsError(type)) {
                return false;
            }
        }
        members.add(node.toSourceCode().strip());
        return true;
    }

    private static TypeSymbol typeOf(Node node, SyntaxNodeAnalysisContext context) {
        Optional<Symbol> symbol = context.semanticModel().symbol(node);
        if (symbol.isEmpty()) {
            return null;
        }
        if (symbol.get() instanceof TypeDefinitionSymbol definition) {
            return definition.typeDescriptor();
        }
        return symbol.get() instanceof TypeSymbol type ? type : null;
    }

    private static boolean isError(TypeSymbol type) {
        TypeSymbol raw = type instanceof TypeReferenceTypeSymbol reference ? reference.typeDescriptor() : type;
        return raw.typeKind() == TypeDescKind.ERROR;
    }

    private static boolean containsError(TypeSymbol type) {
        TypeSymbol raw = type instanceof TypeReferenceTypeSymbol reference ? reference.typeDescriptor() : type;
        return raw instanceof UnionTypeSymbol union && union.memberTypeDescriptors().stream()
                .anyMatch(member -> isError(member) || containsError(member));
    }

    private static String toMappingLiteral(Map<String, String> values) {
        return values.entrySet().stream()
                .map(entry -> toBallerinaString(entry.getKey()) + ":" + toBallerinaString(entry.getValue()))
                .collect(Collectors.joining(",", "{", "}"));
    }
}
