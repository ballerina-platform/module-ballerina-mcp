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
import io.ballerina.compiler.syntax.tree.AnnotationNode;
import io.ballerina.compiler.syntax.tree.DefaultableParameterNode;
import io.ballerina.compiler.syntax.tree.ExpressionNode;
import io.ballerina.compiler.syntax.tree.FunctionDefinitionNode;
import io.ballerina.compiler.syntax.tree.FunctionSignatureNode;
import io.ballerina.compiler.syntax.tree.IncludedRecordParameterNode;
import io.ballerina.compiler.syntax.tree.MappingConstructorExpressionNode;
import io.ballerina.compiler.syntax.tree.MappingFieldNode;
import io.ballerina.compiler.syntax.tree.MetadataNode;
import io.ballerina.compiler.syntax.tree.ModulePartNode;
import io.ballerina.compiler.syntax.tree.Node;
import io.ballerina.compiler.syntax.tree.NodeFactory;
import io.ballerina.compiler.syntax.tree.NodeList;
import io.ballerina.compiler.syntax.tree.NodeParser;
import io.ballerina.compiler.syntax.tree.ParameterNode;
import io.ballerina.compiler.syntax.tree.QualifiedNameReferenceNode;
import io.ballerina.compiler.syntax.tree.RequiredParameterNode;
import io.ballerina.compiler.syntax.tree.SeparatedNodeList;
import io.ballerina.compiler.syntax.tree.SpecificFieldNode;
import io.ballerina.projects.DocumentId;
import io.ballerina.stdlib.mcp.plugin.DocumentRewriter;
import io.ballerina.stdlib.mcp.plugin.McpModule;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static io.ballerina.compiler.syntax.tree.SyntaxKind.CLOSE_BRACE_TOKEN;
import static io.ballerina.compiler.syntax.tree.SyntaxKind.OPEN_BRACE_TOKEN;
import static io.ballerina.stdlib.mcp.plugin.endpointyaml.generator.EndpointYamlGenerator.unescapeIdentifier;
import static io.ballerina.stdlib.mcp.plugin.v2.Utils.ARGUMENT_ANNOTATION_NAME;
import static io.ballerina.stdlib.mcp.plugin.v2.Utils.TOOL_ANNOTATION_NAME;
import static io.ballerina.stdlib.mcp.plugin.v2.Utils.getToolAnnotationNode;

/**
 * Updates MCP tool annotations in Ballerina source files, and replaces the record type arguments of
 * {@code mcp:elicitForm} calls with their generated form schemas.
 * 
 * <p>This modifier takes the analysis results from {@link RemoteFunctionAnalysisTask} and
 * {@link ElicitFormAnalysisTask} and applies them to the source code.</p>
 */
public class McpSourceModifier {
    private final Map<DocumentId, ModifierContext> modifierContextMap;

    /**
     * Creates a new source modifier with the given modifier context map.
     * 
     * @param modifierContextMap map containing analysis results for each document
     */
    McpSourceModifier(Map<DocumentId, ModifierContext> modifierContextMap) {
        this.modifierContextMap = modifierContextMap;
    }

    public Set<DocumentId> documentIds() {
        return modifierContextMap.keySet();
    }

    /**
     * Returns the rewriter of the given document. Tool annotations are only generated when the document can
     * reference this module's annotations; form schemas need no prefix.
     *
     * @param documentId    the document
     * @param semanticModel the semantic model of the document's module
     * @param modulePart    the root node of the document
     * @return the rewriter, or empty if the document has no analysis results
     */
    public Optional<DocumentRewriter> rewriter(DocumentId documentId, SemanticModel semanticModel,
                                               ModulePartNode modulePart) {
        ModifierContext modifierContext = modifierContextMap.get(documentId);
        if (modifierContext == null) {
            return Optional.empty();
        }
        Optional<String> modulePrefix = McpModule.V2.prefixIn(semanticModel, modulePart);
        return Optional.of(new V2DocumentRewriter(semanticModel, modifierContext, modulePrefix.orElse(null)));
    }

    private static final class V2DocumentRewriter implements DocumentRewriter {
        private final SemanticModel semanticModel;
        private final ModifierContext modifierContext;
        private final String modulePrefix;

        V2DocumentRewriter(SemanticModel semanticModel, ModifierContext modifierContext, String modulePrefix) {
            this.semanticModel = semanticModel;
            this.modifierContext = modifierContext;
            this.modulePrefix = modulePrefix;
        }

        @Override
        public Optional<ExpressionNode> rewriteArgument(ExpressionNode original) {
            return Optional.ofNullable(modifierContext.getFormSchemaMap().get(original))
                    .map(NodeParser::parseExpression);
        }

        @Override
        public FunctionDefinitionNode rewriteFunction(FunctionDefinitionNode original,
                                                      FunctionDefinitionNode transformed) {
            ToolAnnotationConfig config = modifierContext.getAnnotationConfigMap().get(original);
            if (modulePrefix == null) {
                return transformed;
            }
            FunctionDefinitionNode described = withArgumentDescriptions(transformed,
                    modifierContext.getArgumentDescriptions(original));
            if (config == null) {
                return described;
            }
            // The analysis results are keyed by the original nodes, so annotations are looked up on those.
            MetadataNode newMetadata = createOrUpdateMetadata(original, getModifiedAnnotation(config));
            return described.modify().withMetadata(newMetadata).apply();
        }

        private AnnotationNode getModifiedAnnotation(ToolAnnotationConfig config) {
            String mappingConstructorExpression = generateConfigMappingConstructor(config);
            String annotationString = "@" + modulePrefix + ":" + TOOL_ANNOTATION_NAME + mappingConstructorExpression;
            return NodeParser.parseAnnotation(annotationString);
        }

        private String generateConfigMappingConstructor(ToolAnnotationConfig config) {
            if (config.suppliedConfig() != null) {
                return generatePreservedConfig(config);
            }
            return generateConfigMappingConstructor(config, OPEN_BRACE_TOKEN.stringValue(),
                    CLOSE_BRACE_TOKEN.stringValue());
        }

        private String generatePreservedConfig(ToolAnnotationConfig config) {
            // The mapping's initializer is inside the let scope, so avoid capturing user identifiers.
            String prefix = "__mcpTool";
            while (config.suppliedConfig().contains(prefix)) {
                prefix += "_";
            }
            String supplied = prefix + "Config";
            String input = prefix + "Input";
            String output = prefix + "Output";
            String scopes = prefix + "Scopes";
            String inputFields = prefix + "InputFields";
            String outputFields = prefix + "OutputFields";
            String scopeFields = prefix + "ScopeFields";
            // Evaluate the supplied mapping once, including shorthand, spreads and record defaults.
            return "{...(let " + modulePrefix + ":McpToolConfig " + supplied + " = "
                    + config.suppliedConfig() + ", " + modulePrefix + ":InputSchema? " + input + " = "
                    + supplied + ".schema, "
                    + modulePrefix + ":OutputSchema? " + output + " = " + supplied + ".outputSchema, "
                    + "string[]? " + scopes + " = " + supplied + ".scopes, "
                    + "record {| " + modulePrefix + ":InputSchema schema?; |} " + inputFields + " = "
                    + input + " is " + modulePrefix + ":InputSchema ? {schema:" + input + "} : {}, "
                    + "record {| " + modulePrefix + ":OutputSchema outputSchema?; |} " + outputFields + " = "
                    + output + " is " + modulePrefix + ":OutputSchema ? {outputSchema:" + output + "} : {}, "
                    + "record {| string[] scopes?; |} " + scopeFields + " = "
                    + scopes + " is string[] ? {scopes:" + scopes + "} : {} in {"
                    + "description:" + supplied + ".description ?: " + config.description() + ","
                    + "..." + inputFields + ",..." + outputFields + ",structuredOutput:" + supplied
                    + ".structuredOutput,..." + scopeFields + "})}";
        }

        private String generateConfigMappingConstructor(ToolAnnotationConfig config, String openBraceSource,
                                                        String closeBraceSource) {
            StringBuilder sb = new StringBuilder();
            sb.append(openBraceSource);
            sb.append("description:").append(config.description()).append(",");
            sb.append("schema:").append(config.schema()).append(",");
            sb.append("outputSchema:").append(config.outputSchema()).append(",");
            sb.append("structuredOutput:").append(config.structuredOutput());
            // Scopes are enforced by the server only; they are carried through unchanged.
            if (config.scopes() != null) {
                sb.append(",scopes:").append(config.scopes());
            }
            sb.append(closeBraceSource);
            return sb.toString();
        }

        // Doc-comment descriptions go into each parameter's '@mcp:Argument', unless it already has one.
        private FunctionDefinitionNode withArgumentDescriptions(FunctionDefinitionNode function,
                                                                Map<String, String> descriptions) {
            if (descriptions.isEmpty()) {
                return function;
            }
            SeparatedNodeList<ParameterNode> parameters = function.functionSignature().parameters();
            List<Node> rebuilt = new ArrayList<>();
            for (int i = 0; i < parameters.size(); i++) {
                rebuilt.add(withArgumentDescription(parameters.get(i), descriptions));
                if (i < parameters.separatorSize()) {
                    rebuilt.add(parameters.getSeparator(i));
                }
            }
            FunctionSignatureNode signature = function.functionSignature().modify()
                    .withParameters(NodeFactory.createSeparatedNodeList(rebuilt)).apply();
            return function.modify().withFunctionSignature(signature).apply();
        }

        private ParameterNode withArgumentDescription(ParameterNode parameter, Map<String, String> descriptions) {
            if (parameter instanceof RequiredParameterNode required && required.paramName().isPresent()) {
                NodeList<AnnotationNode> annotations = describe(required.annotations(),
                        descriptions.get(unescapeIdentifier(required.paramName().get().text())));
                return annotations == null ? parameter : required.modify().withAnnotations(annotations).apply();
            }
            if (parameter instanceof DefaultableParameterNode defaultable && defaultable.paramName().isPresent()) {
                NodeList<AnnotationNode> annotations = describe(defaultable.annotations(),
                        descriptions.get(unescapeIdentifier(defaultable.paramName().get().text())));
                return annotations == null ? parameter : defaultable.modify().withAnnotations(annotations).apply();
            }
            if (parameter instanceof IncludedRecordParameterNode included && included.paramName().isPresent()) {
                NodeList<AnnotationNode> annotations = describe(included.annotations(),
                        descriptions.get(unescapeIdentifier(included.paramName().get().text())));
                return annotations == null ? parameter : included.modify().withAnnotations(annotations).apply();
            }
            return parameter;
        }

        private NodeList<AnnotationNode> describe(NodeList<AnnotationNode> annotations, String description) {
            if (description == null) {
                return null;
            }
            List<AnnotationNode> updated = new ArrayList<>();
            boolean described = false;
            for (AnnotationNode annotation : annotations) {
                if (!isArgumentAnnotation(annotation)) {
                    updated.add(annotation);
                    continue;
                }
                SeparatedNodeList<MappingFieldNode> fields = annotation.annotValue()
                        .map(MappingConstructorExpressionNode::fields).orElseGet(NodeFactory::createSeparatedNodeList);
                if (fields.stream().anyMatch(field -> field instanceof SpecificFieldNode specific
                        && "description".equals(Utils.fieldKey(specific)))) {
                    return null;
                }
                // A field can end with a line comment, which would swallow anything on the same line.
                String supplied = fields.stream().map(field -> field.toSourceCode().strip() + "\n, ")
                        .collect(Collectors.joining());
                updated.add(argumentAnnotation(supplied + "description: " + description));
                described = true;
            }
            if (!described) {
                updated.add(argumentAnnotation("description: " + description));
            }
            return NodeFactory.createNodeList(updated);
        }

        private boolean isArgumentAnnotation(AnnotationNode annotation) {
            return annotation.annotReference() instanceof QualifiedNameReferenceNode reference
                    && unescapeIdentifier(modulePrefix).equals(unescapeIdentifier(reference.modulePrefix().text()))
                    && ARGUMENT_ANNOTATION_NAME.equals(unescapeIdentifier(reference.identifier().text()));
        }

        private AnnotationNode argumentAnnotation(String fields) {
            return NodeParser.parseAnnotation("@" + modulePrefix + ":" + ARGUMENT_ANNOTATION_NAME
                    + " {" + fields + "} ");
        }

        private MetadataNode createOrUpdateMetadata(FunctionDefinitionNode functionDefinitionNode,
                                                    AnnotationNode modifiedAnnotationNode) {
            if (functionDefinitionNode.metadata().isEmpty()) {
                return createMetadata(modifiedAnnotationNode);
            }

            MetadataNode existingMetadata = functionDefinitionNode.metadata().get();
            Optional<AnnotationNode> toolAnnotationNode = getToolAnnotationNode(semanticModel, functionDefinitionNode);

            if (toolAnnotationNode.isPresent()) {
                return modifyMetadata(existingMetadata, toolAnnotationNode.get(), modifiedAnnotationNode);
            } else {
                return modifyWithToolAnnotation(existingMetadata, modifiedAnnotationNode);
            }
        }

        private MetadataNode modifyWithToolAnnotation(MetadataNode metadata, AnnotationNode annotationNode) {
            List<AnnotationNode> updatedAnnotations = new ArrayList<>();
            metadata.annotations().forEach(updatedAnnotations::add);
            updatedAnnotations.add(annotationNode);
            return metadata.modify()
                    .withAnnotations(NodeFactory.createNodeList(updatedAnnotations))
                    .apply();
        }

        private MetadataNode modifyMetadata(MetadataNode metadata, AnnotationNode toolAnnotationNode,
                                            AnnotationNode modifiedAnnotationNode) {
            List<AnnotationNode> updatedAnnotations = new ArrayList<>();
            for (AnnotationNode annotation : metadata.annotations()) {
                if (annotation.equals(toolAnnotationNode)) {
                    updatedAnnotations.add(modifiedAnnotationNode);
                } else {
                    updatedAnnotations.add(annotation);
                }
            }
            return metadata.modify().withAnnotations(NodeFactory.createNodeList(updatedAnnotations)).apply();
        }

        private MetadataNode createMetadata(AnnotationNode annotationNode) {
            NodeList<AnnotationNode> annotationNodeList = NodeFactory.createNodeList(annotationNode);
            return NodeFactory.createMetadataNode(null, annotationNodeList);
        }
    }
}
