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

import io.ballerina.lib.jsonschema.plugin.DocCommentModificationTask;
import io.ballerina.projects.DocumentId;
import io.ballerina.projects.plugins.CodeModifier;
import io.ballerina.projects.plugins.CodeModifierContext;

import java.util.HashMap;
import java.util.Map;

import static io.ballerina.compiler.syntax.tree.SyntaxKind.FUNCTION_CALL;
import static io.ballerina.compiler.syntax.tree.SyntaxKind.OBJECT_METHOD_DEFINITION;
import static io.ballerina.compiler.syntax.tree.SyntaxKind.SERVICE_DECLARATION;

/**
 * Code modifier for processing MCP tool annotations on remote functions.
 * 
 * <p>This modifier analyzes object method definitions and automatically generates
 * or updates MCP tool annotations with schema information during compilation.</p>
 */
public class McpCodeModifier extends CodeModifier {
    private final Map<DocumentId, ModifierContext> modifierContextMap = new HashMap<>();
    private final McpSourceModifier sourceModifier = new McpSourceModifier(modifierContextMap);
    private final ToolTypeScope toolTypeScope = new ToolTypeScope();

    /**
     * Returns a task that copies doc comments into {@code @jsonschema} annotations for the types and tools the
     * run-time schemas need.
     *
     * @return the task, scoped by this modifier's analysis tasks
     */
    public DocCommentModificationTask docCommentTask() {
        return new DocCommentModificationTask(toolTypeScope);
    }

    /**
     * Returns the source rewrites collected by this modifier's analysis tasks. They are applied by the shared
     * {@code McpDocumentModifier}, together with the root module's.
     *
     * @return the source modifier
     */
    public McpSourceModifier sourceModifier() {
        return sourceModifier;
    }

    @Override
    public void init(CodeModifierContext codeModifierContext) {
        codeModifierContext.addSyntaxNodeAnalysisTask(new RemoteFunctionAnalysisTask(modifierContextMap, toolTypeScope),
                OBJECT_METHOD_DEFINITION);
        codeModifierContext.addSyntaxNodeAnalysisTask(new ElicitFormAnalysisTask(modifierContextMap), FUNCTION_CALL);
        codeModifierContext.addSyntaxNodeAnalysisTask(new AdvancedServiceAnalysisTask(), SERVICE_DECLARATION);
        codeModifierContext.addSyntaxNodeAnalysisTask(new ProtocolSessionAnalysisTask(), SERVICE_DECLARATION);
    }
}
