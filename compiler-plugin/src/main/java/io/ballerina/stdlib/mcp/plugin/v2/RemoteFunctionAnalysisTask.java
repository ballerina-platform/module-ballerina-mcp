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
import io.ballerina.compiler.api.symbols.FunctionSymbol;
import io.ballerina.compiler.api.symbols.ObjectTypeSymbol;
import io.ballerina.compiler.api.symbols.Symbol;
import io.ballerina.compiler.api.symbols.SymbolKind;
import io.ballerina.compiler.api.symbols.TypeReferenceTypeSymbol;
import io.ballerina.compiler.api.symbols.TypeSymbol;
import io.ballerina.compiler.api.symbols.VariableSymbol;
import io.ballerina.compiler.syntax.tree.AnnotationNode;
import io.ballerina.compiler.syntax.tree.ClassDefinitionNode;
import io.ballerina.compiler.syntax.tree.ExpressionNode;
import io.ballerina.compiler.syntax.tree.FunctionDefinitionNode;
import io.ballerina.compiler.syntax.tree.MappingFieldNode;
import io.ballerina.compiler.syntax.tree.NodeFactory;
import io.ballerina.compiler.syntax.tree.NodeLocation;
import io.ballerina.compiler.syntax.tree.NodeParser;
import io.ballerina.compiler.syntax.tree.ObjectConstructorExpressionNode;
import io.ballerina.compiler.syntax.tree.SeparatedNodeList;
import io.ballerina.compiler.syntax.tree.SpecificFieldNode;
import io.ballerina.compiler.syntax.tree.SyntaxKind;
import io.ballerina.projects.Document;
import io.ballerina.projects.DocumentId;
import io.ballerina.projects.plugins.AnalysisTask;
import io.ballerina.projects.plugins.SyntaxNodeAnalysisContext;
import io.ballerina.stdlib.mcp.plugin.v2.diagnostics.CompilationDiagnostic;
import io.ballerina.tools.diagnostics.Diagnostic;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static io.ballerina.stdlib.mcp.plugin.v2.ToolAnnotationConfig.DESCRIPTION_FIELD_NAME;
import static io.ballerina.stdlib.mcp.plugin.v2.ToolAnnotationConfig.OUTPUT_SCHEMA_FIELD_NAME;
import static io.ballerina.stdlib.mcp.plugin.v2.ToolAnnotationConfig.SCHEMA_FIELD_NAME;
import static io.ballerina.stdlib.mcp.plugin.v2.ToolAnnotationConfig.SCOPES_FIELD_NAME;
import static io.ballerina.stdlib.mcp.plugin.v2.ToolAnnotationConfig.STRUCTURED_OUTPUT_FIELD_NAME;
import static io.ballerina.stdlib.mcp.plugin.v2.Utils.getToolAnnotationNode;
import static io.ballerina.stdlib.mcp.plugin.v2.Utils.isMcpServiceFunction;
import static io.ballerina.stdlib.mcp.plugin.v2.Utils.validateParameterTypes;
import static io.ballerina.stdlib.mcp.plugin.v2.diagnostics.CompilationDiagnostic.UNABLE_TO_GENERATE_OUTPUT_SCHEMA;
import static io.ballerina.stdlib.mcp.plugin.v2.diagnostics.CompilationDiagnostic.UNABLE_TO_GENERATE_SCHEMA_FOR_FUNCTION;

/**
 * Analysis task that processes remote function definitions to generate MCP tool annotation configurations.
 * 
 * <p>This task analyzes function signatures, extracts parameter schemas, and creates tool annotation
 * configurations that will be used by {@link McpSourceModifier} to update source code.</p>
 */
public class RemoteFunctionAnalysisTask implements AnalysisTask<SyntaxNodeAnalysisContext> {
    public static final String EMPTY_STRING = "";
    public static final String NIL_EXPRESSION = "()";
    private static final Set<String> TOOL_CONFIG_FIELDS = Set.of(DESCRIPTION_FIELD_NAME, SCHEMA_FIELD_NAME,
            OUTPUT_SCHEMA_FIELD_NAME, STRUCTURED_OUTPUT_FIELD_NAME, SCOPES_FIELD_NAME);

    private final Map<DocumentId, ModifierContext> modifierContextMap;
    private final ToolTypeScope toolTypeScope;
    private SyntaxNodeAnalysisContext context;

    /**
     * Creates a new analysis task with the given modifier context map.
     * 
     * @param modifierContextMap map to store analysis results for each document
     */
    RemoteFunctionAnalysisTask(Map<DocumentId, ModifierContext> modifierContextMap, ToolTypeScope toolTypeScope) {
        this.modifierContextMap = modifierContextMap;
        this.toolTypeScope = toolTypeScope;
    }

    /**
     * Performs analysis on a function definition node to extract tool annotation information.
     * 
     * @param context the syntax node analysis context containing the function definition
     */
    @Override
    public void perform(SyntaxNodeAnalysisContext context) {
        this.context = context;

        FunctionDefinitionNode functionDefinitionNode = (FunctionDefinitionNode) context.node();

        if (!isMcpServiceFunction(context.semanticModel(), functionDefinitionNode)) {
            Document document = context.currentPackage().module(context.moduleId()).document(context.documentId());
            if (isDynamicBasicService(functionDefinitionNode, document, context.semanticModel())) {
                getToolAnnotationNode(context.semanticModel(), functionDefinitionNode).ifPresent(annotation ->
                        getFunctionSymbol(functionDefinitionNode).ifPresent(function -> {
                            toolTypeScope.addTool(context.currentPackage(), function);
                            validateOutputPolicy(annotation, function, functionDefinitionNode.location());
                        }));
            }
            return;
        }

        Optional<FunctionSymbol> functionSymbol = getFunctionSymbol(functionDefinitionNode);
        if (functionSymbol.isEmpty()) {
            return;
        }

        if (!validateParameterTypes(functionSymbol.get(), functionDefinitionNode, context)) {
            return;
        }

        AnnotationNode toolAnnotationNode = getToolAnnotationNode(
                context.semanticModel(), functionDefinitionNode
        ).orElse(null);

        toolTypeScope.addTool(context.currentPackage(), functionSymbol.get());
        // jsonschema can't describe xml, so such a tool needs its input schema in the annotation.
        if (!suppliesInputSchema(toolAnnotationNode) && !SchemaUtils.hasJsonArguments(functionSymbol.get())) {
            reportDiagnostic(CompilationDiagnostic.getDiagnostic(UNABLE_TO_GENERATE_SCHEMA_FOR_FUNCTION, context,
                    functionSymbol.get().getLocation().orElse(functionDefinitionNode.location()),
                    functionSymbol.get().getName().orElse(Utils.UNKNOWN_SYMBOL + "Function")));
        }
        NodeLocation functionNodeLocation = functionDefinitionNode.location();
        ToolAnnotationConfig config = createAnnotationConfig(functionSymbol.get(), functionNodeLocation,
                toolAnnotationNode);
        addToModifierContext(context, functionDefinitionNode, config);
    }

    private ToolAnnotationConfig createAnnotationConfig(FunctionSymbol functionSymbol,
                                                        NodeLocation functionNodeLocation,
                                                        AnnotationNode annotationNode) {
        String functionName = functionSymbol.getName().orElse(Utils.UNKNOWN_SYMBOL + "Function");
        // Doc-comment lines are joined with spaces, as in the 1.x API.
        String description = SchemaUtils.toBallerinaString(
                Objects.requireNonNullElse(Utils.getDescription(functionSymbol), functionName).replaceAll("\\R", " "));
        if (annotationNode == null) {
            return new ToolAnnotationConfig(description, NIL_EXPRESSION, NIL_EXPRESSION, NIL_EXPRESSION, null, null,
                    SchemaUtils.argumentDescriptions(functionSymbol));
        }
        SeparatedNodeList<MappingFieldNode> fields = annotationNode.annotValue().isEmpty()
                ? NodeFactory.createSeparatedNodeList() : annotationNode.annotValue().get().fields();
        Map<String, ExpressionNode> fieldValues = extractFieldValues(fields);
        AnnotationValues.Value policy = AnnotationValues.field(annotationNode, STRUCTURED_OUTPUT_FIELD_NAME,
                null, context);
        AnnotationValues.Value suppliedSchema = AnnotationValues.field(annotationNode, OUTPUT_SCHEMA_FIELD_NAME,
                null, context);
        validateOutputPolicy(annotationNode, functionSymbol, functionNodeLocation);
        AnnotationValues.Value inputSchema = AnnotationValues.field(annotationNode, SCHEMA_FIELD_NAME, null, context);
        if ((fieldValues.containsKey(SCHEMA_FIELD_NAME) || inputSchema.known() && inputSchema.value() != null)
                && functionSymbol.typeDescriptor().params()
                        .map(params -> params.stream()
                                .anyMatch(param -> Utils.getMcpArgumentHeaderName(param).isPresent()))
                        .orElse(false)) {
            reportDiagnostic(CompilationDiagnostic.getDiagnostic(
                    CompilationDiagnostic.MCP_ARGUMENT_WITH_EXPLICIT_SCHEMA, context, functionNodeLocation,
                    functionName));
        }
        // A rebuilt mapping carries only the fields read here, so any other field keeps the supplied mapping.
        boolean rebuildable = fields.stream().allMatch(field -> field instanceof SpecificFieldNode specific
                && specific.valueExpr().isPresent() && TOOL_CONFIG_FIELDS.contains(Utils.fieldKey(specific)));
        if (!rebuildable || !policy.known() || !suppliedSchema.known()) {
            return new ToolAnnotationConfig(description, NIL_EXPRESSION, NIL_EXPRESSION, NIL_EXPRESSION, null,
                    annotationNode.annotValue().orElseThrow().toSourceCode(),
                    SchemaUtils.argumentDescriptions(functionSymbol));
        }
        if (fieldValues.containsKey(DESCRIPTION_FIELD_NAME)) {
            // Ends any trailing comment, which would otherwise swallow the rest of the generated mapping.
            description = fieldValues.get(DESCRIPTION_FIELD_NAME).toSourceCode() + "\n";
        }
        String parameters = fieldValues.containsKey(SCHEMA_FIELD_NAME)
                ? fieldValues.get(SCHEMA_FIELD_NAME).toSourceCode() : NIL_EXPRESSION;
        String structuredOutput = fieldValues.containsKey(STRUCTURED_OUTPUT_FIELD_NAME)
                ? fieldValues.get(STRUCTURED_OUTPUT_FIELD_NAME).toSourceCode() : NIL_EXPRESSION;
        String outputSchema = fieldValues.containsKey(OUTPUT_SCHEMA_FIELD_NAME)
                && !(suppliedSchema.known() && suppliedSchema.value() == null)
                ? fieldValues.get(OUTPUT_SCHEMA_FIELD_NAME).toSourceCode() : NIL_EXPRESSION;
        String scopes = fieldValues.containsKey(SCOPES_FIELD_NAME)
                ? fieldValues.get(SCOPES_FIELD_NAME).toSourceCode() : null;
        return new ToolAnnotationConfig(description, parameters, outputSchema, structuredOutput, scopes, null,
                SchemaUtils.argumentDescriptions(functionSymbol));
    }

    private void validateOutputPolicy(AnnotationNode annotation, FunctionSymbol function, NodeLocation location) {
        String mode = ProtocolSessionAnalysisTask.protocolMode(context.node().parent(), context);
        if (!"auto".equals(mode) && !"modern".equals(mode)) {
            return;
        }
        AnnotationValues.Value policy = AnnotationValues.field(annotation, STRUCTURED_OUTPUT_FIELD_NAME, null, context);
        AnnotationValues.Value schema = AnnotationValues.field(annotation, OUTPUT_SCHEMA_FIELD_NAME, null, context);
        String functionName = function.getName().orElse(Utils.UNKNOWN_SYMBOL + "Function");
        if (policy.known() && Boolean.FALSE.equals(policy.value()) && schema.known() && schema.value() != null) {
            reportDiagnostic(CompilationDiagnostic.getDiagnostic(
                    CompilationDiagnostic.UNSTRUCTURED_OUTPUT_WITH_OUTPUT_SCHEMA, context, location, functionName));
        }
        if (policy.known() && Boolean.TRUE.equals(policy.value()) && schema.known() && schema.value() == null
                && !SchemaUtils.hasStructuredOutput(function, context)) {
            reportDiagnostic(CompilationDiagnostic.getDiagnostic(
                    UNABLE_TO_GENERATE_OUTPUT_SCHEMA, context, location, functionName));
        }
    }

    static boolean isDynamicBasicService(FunctionDefinitionNode function, Document document, SemanticModel model) {
        if (function.parent() instanceof ObjectConstructorExpressionNode object) {
            Optional<Symbol> enclosing = model.symbol(object.parent());
            if (enclosing.isPresent() && enclosing.get() instanceof VariableSymbol variable) {
                return isBasicServiceType(variable.typeDescriptor());
            }
            return model.expectedType(document, object.lineRange().startLine())
                    .map(RemoteFunctionAnalysisTask::isBasicServiceType).orElse(false);
        }
        if (function.parent() instanceof ClassDefinitionNode definition) {
            return model.symbol(definition)
                    .filter(ObjectTypeSymbol.class::isInstance).map(ObjectTypeSymbol.class::cast)
                    .map(RemoteFunctionAnalysisTask::isBasicServiceType).orElse(false);
        }
        return false;
    }

    private static boolean isBasicServiceType(TypeSymbol type) {
        if (Utils.isMcpModuleSymbol(type) && "StreamableHttpService".equals(type.getName().orElse(""))) {
            return true;
        }
        if (type instanceof TypeReferenceTypeSymbol reference) {
            return isBasicServiceType(reference.typeDescriptor());
        }
        return type instanceof ObjectTypeSymbol object && object.typeInclusions().stream()
                .anyMatch(RemoteFunctionAnalysisTask::isBasicServiceType);
    }

    private Optional<FunctionSymbol> getFunctionSymbol(FunctionDefinitionNode functionDefinitionNode) {
        Optional<Symbol> functionSymbol = context.semanticModel().symbol(functionDefinitionNode);
        return functionSymbol.filter(symbol -> symbol.kind() == SymbolKind.FUNCTION
                || symbol.kind() == SymbolKind.METHOD).map(FunctionSymbol.class::cast);
    }

    private Map<String, ExpressionNode> extractFieldValues(SeparatedNodeList<MappingFieldNode> fields) {
        return fields.stream()
                .filter(field -> field.kind() == SyntaxKind.SPECIFIC_FIELD)
                .map(field -> (SpecificFieldNode) field)
                .filter(field -> field.valueExpr().isPresent())
                .collect(Collectors.toMap(
                        Utils::fieldKey,
                        field -> field.valueExpr().orElse(NodeParser.parseExpression(NIL_EXPRESSION)),
                        // The compiler reports a duplicate key; keep analysing instead of failing here.
                        (first, second) -> second
                ));
    }

    private boolean suppliesInputSchema(AnnotationNode annotation) {
        if (annotation == null) {
            return false;
        }
        AnnotationValues.Value schema = AnnotationValues.field(annotation, SCHEMA_FIELD_NAME, null, context);
        return !schema.known() || schema.value() != null;
    }

    private void reportDiagnostic(Diagnostic diagnostic) {
        this.context.reportDiagnostic(diagnostic);
    }

    private void addToModifierContext(SyntaxNodeAnalysisContext context, FunctionDefinitionNode functionDefinitionNode,
                                      ToolAnnotationConfig toolAnnotationConfig) {
        this.modifierContextMap.computeIfAbsent(context.documentId(), document -> new ModifierContext())
                .add(functionDefinitionNode, toolAnnotationConfig);
    }
}
