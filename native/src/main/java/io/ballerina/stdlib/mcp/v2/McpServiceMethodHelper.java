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

package io.ballerina.stdlib.mcp.v2;

import io.ballerina.runtime.api.Environment;
import io.ballerina.runtime.api.creators.ErrorCreator;
import io.ballerina.runtime.api.creators.TypeCreator;
import io.ballerina.runtime.api.creators.ValueCreator;
import io.ballerina.runtime.api.flags.SymbolFlags;
import io.ballerina.runtime.api.flags.TypeFlags;
import io.ballerina.runtime.api.types.ArrayType;
import io.ballerina.runtime.api.types.Field;
import io.ballerina.runtime.api.types.FiniteType;
import io.ballerina.runtime.api.types.Parameter;
import io.ballerina.runtime.api.types.PredefinedTypes;
import io.ballerina.runtime.api.types.RecordType;
import io.ballerina.runtime.api.types.RemoteMethodType;
import io.ballerina.runtime.api.types.ServiceType;
import io.ballerina.runtime.api.types.Type;
import io.ballerina.runtime.api.types.TypeTags;
import io.ballerina.runtime.api.types.UnionType;
import io.ballerina.runtime.api.utils.IdentifierUtils;
import io.ballerina.runtime.api.utils.StringUtils;
import io.ballerina.runtime.api.utils.TypeUtils;
import io.ballerina.runtime.api.utils.ValueUtils;
import io.ballerina.runtime.api.values.BArray;
import io.ballerina.runtime.api.values.BError;
import io.ballerina.runtime.api.values.BMap;
import io.ballerina.runtime.api.values.BObject;
import io.ballerina.runtime.api.values.BString;
import io.ballerina.runtime.api.values.BTypedesc;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static io.ballerina.runtime.api.utils.StringUtils.fromString;

/**
 * Utility class for invoking MCP service remote methods from Java via Ballerina interop.
 * <p>
 * Not instantiable.
 */
public final class McpServiceMethodHelper {

    private static final String TOOLS_FIELD_NAME = "tools";
    private static final String NAME_FIELD_NAME = "name";
    private static final String DESCRIPTION_FIELD_NAME = "description";
    private static final String SCHEMA_FIELD_NAME = "schema";
    private static final String INPUT_SCHEMA_FIELD_NAME = "inputSchema";
    private static final String OUTPUT_SCHEMA_FIELD_NAME = "outputSchema";
    private static final String STRUCTURED_OUTPUT_FIELD_NAME = "structuredOutput";
    private static final String STRUCTURED_CONTENT_FIELD_NAME = "structuredContent";
    private static final String ARGUMENTS_FIELD_NAME = "arguments";
    private static final String CONTENT_FIELD_NAME = "content";
    private static final String TYPE_FIELD_NAME = "type";
    private static final String TEXT_FIELD_NAME = "text";

    private static final String ANNOTATION_MCP_TOOL = "Tool";
    private static final String ANNOTATION_MCP_ARGUMENT = "Argument";
    private static final String HEADER_NAME_FIELD_NAME = "headerName";
    private static final String HEADER_TYPES_FIELD_NAME = "headerTypes";
    private static final String OUTPUT_FIELD_NAME = "output";
    private static final String HEADERS_FIELD_NAME = "headers";
    private static final String DESCRIPTIONS_FIELD_NAME = "descriptions";
    private static final String GENERATED_SCHEMAS = "mcp.generatedSchemas";
    private static final String IS_ERROR_FIELD_NAME = "isError";
    private static final String PARAMETER_BINDING_ERROR = "ParameterBindingError";
    private static final String SESSION_REQUIRED_ERROR = "SessionRequiredError";
    private static final String MESSAGE_FIELD_NAME = "message";

    // Conversion failures read "'<source>' value cannot be converted to '<target>': <reasons>".
    // The source is the internal type of the readonly clone the argument arrived in, so only the
    // reasons that follow are of any use to a caller.
    private static final Pattern CONVERSION_FAILURE_PREFIX =
            Pattern.compile("^'.*?' value cannot be converted to '.*?':\\s+", Pattern.DOTALL);
    private static final String TYPE_TEXT_CONTENT = "TextContent";
    private static final String TEXT_VALUE_NAME = "text";
    private static final String MCP_SERVICE_FIELD = "mcpService";

    // MCP HTTP session and metadata-related constants
    private static final String MCP_PACKAGE_NAME = "mcp.v2";
    private static final String SESSION_TYPE_NAME = "HttpSession";
    private static final String META_TYPE_NAME = "RequestMeta";
    private static final String META_FIELD_NAME = "_meta";
    private static final String CALL_TOOL_PARAMS_TYPE_NAME = "CallToolParams";
    private static final String AUTH_CONTEXT_TYPE_NAME = "AuthContext";
    private static final String CONTEXT_TYPE_NAME = "Context";
    private static final String INPUT_REQUIRED_RESULT_TYPE_NAME = "InputRequiredResult";
    private static final String INSUFFICIENT_SCOPE_ERROR = "InsufficientScopeError";
    private static final String SCOPES_FIELD_NAME = "scopes";

    // Advanced service remote method names
    private static final String ON_CALL_TOOL_METHOD = "onCallTool";
    private static final String ON_LIST_TOOLS_METHOD = "onListTools";

    // HTTP Headers-related constants
    private static final String HTTP_PACKAGE_NAME = "http";
    private static final String HEADERS_TYPE_NAME = "Headers";
    private static final String REQUEST_TYPE_NAME = "Request";

    // @http:Header annotation-related constants
    private static final String PARAM_ANNOT_PREFIX = "$param$.";
    private static final String FIELD_ANNOT_PREFIX = "$field$.";
    private static final String HEADER_ANNOTATION_NAME = "Header";
    private static final String ANNOTATION_NAME_FIELD = "name";
    private static final String BALLERINA_ORG = "ballerina";
    private static final String COLON = ":";
    private static final String ORG_SEPARATOR = "/";

    private McpServiceMethodHelper() {}

    /**
     * Returns the argument and successful result types of each tool whose annotation leaves a schema to generate.
     *
     * @param mcpService the MCP service
     * @param typed      the type of a tool's entry
     * @return the entries, or an error for a tool whose types can't be described
     */
    public static Object toolTypes(BObject mcpService, BTypedesc typed) {
        RecordType entryType = (RecordType) TypeUtils.getImpliedType(typed.getDescribingType());
        BArray entries = ValueCreator.createArrayValue(TypeCreator.createArrayType(entryType));
        for (RemoteMethodType method : getRemoteMethods(mcpService)) {
            BMap<?, ?> config = getToolAnnotation(method);
            if (config == null) {
                continue;
            }
            BMap<BString, Object> entry = ValueCreator.createRecordValue(entryType);
            entry.put(fromString(NAME_FIELD_NAME), fromString(method.getName()));
            BMap<BString, Object> headers = ValueCreator.createMapValue(TypeCreator.createMapType(
                    PredefinedTypes.TYPE_STRING));
            BMap<BString, Object> headerTypes = ValueCreator.createMapValue(TypeCreator.createMapType(
                    PredefinedTypes.TYPE_STRING));
            BMap<BString, Object> descriptions = ValueCreator.createMapValue(TypeCreator.createMapType(
                    PredefinedTypes.TYPE_STRING));
            if (config.get(fromString(SCHEMA_FIELD_NAME)) == null) {
                Map<String, Field> fields = new LinkedHashMap<>();
                for (Parameter param : method.getParameters()) {
                    if (parameterKind(param, getHeaderAnnotation(method, param)) != ParameterKind.ARGUMENT) {
                        continue;
                    }
                    if (!param.type.isAnydata()) {
                        return ModuleUtils.createServerError("Argument '" + param.name + "' of tool '"
                                + method.getName() + "' is not anydata, so it has no JSON schema");
                    }
                    boolean optional = param.isDefault || param.type.isNilable();
                    String argumentName = IdentifierUtils.decodeIdentifier(param.name);
                    fields.put(argumentName, TypeCreator.createField(param.type, argumentName,
                            optional ? SymbolFlags.OPTIONAL | SymbolFlags.PUBLIC
                                    : SymbolFlags.REQUIRED | SymbolFlags.PUBLIC));
                    BString headerName = getMcpArgumentField(method, param, HEADER_NAME_FIELD_NAME);
                    if (headerName != null) {
                        String headerType = headerType(param.type);
                        if (headerType == null) {
                            return ModuleUtils.createServerError("Argument '" + argumentName + "' of tool '"
                                    + method.getName() + "' has a header but is not a string, int or boolean");
                        }
                        headerTypes.put(fromString(argumentName), fromString(headerType));
                        headers.put(fromString(argumentName), headerName);
                    }
                    BString description = getMcpArgumentField(method, param, DESCRIPTION_FIELD_NAME);
                    if (description != null) {
                        descriptions.put(fromString(argumentName), description);
                    }
                }
                RecordType arguments = TypeCreator.createRecordType(method.getName() + "Arguments",
                        ModuleUtils.getModule(), SymbolFlags.PUBLIC, fields, null, true,
                        TypeFlags.asMask(TypeFlags.ANYDATA, TypeFlags.PURETYPE));
                entry.put(fromString(ARGUMENTS_FIELD_NAME), ValueCreator.createTypedescValue(arguments));
            }
            entry.put(fromString(HEADERS_FIELD_NAME), headers);
            entry.put(fromString(HEADER_TYPES_FIELD_NAME), headerTypes);
            entry.put(fromString(DESCRIPTIONS_FIELD_NAME), descriptions);
            if (config.get(fromString(OUTPUT_SCHEMA_FIELD_NAME)) == null
                    && !Boolean.FALSE.equals(config.get(fromString(STRUCTURED_OUTPUT_FIELD_NAME)))) {
                Type success = OutputTypes.successType(method.getType().getReturnType());
                // Results without a JSON form, or without any result, stay unstructured.
                if (success != null && success.isAnydata()
                        && TypeUtils.getImpliedType(success).getTag() != TypeTags.NULL_TAG) {
                    entry.put(fromString(OUTPUT_FIELD_NAME), ValueCreator.createTypedescValue(success));
                }
            }
            entries.append(entry);
        }
        return entries;
    }

    /**
     * Keeps the schemas generated for the tools of a service, by tool name.
     *
     * @param mcpService the MCP service
     * @param schemas    the generated schemas
     */
    public static void setGeneratedSchemas(BObject mcpService, BMap<?, ?> schemas) {
        mcpService.addNativeData(GENERATED_SCHEMAS, schemas);
    }

    // A schema in the annotation wins over a generated one.
    private static Object toolSchema(BObject mcpService, RemoteMethodType method, BMap<?, ?> config,
                                     String field) {
        Object supplied = config.get(fromString(field));
        if (supplied != null) {
            return supplied;
        }
        if (mcpService.getNativeData(GENERATED_SCHEMAS) instanceof BMap<?, ?> schemas
                && schemas.get(fromString(method.getName())) instanceof BMap<?, ?> generated) {
            return generated.get(fromString(field));
        }
        return null;
    }

    private static BMap<?, ?> getToolAnnotation(RemoteMethodType method) {
        return method.getAnnotations().entrySet().stream()
                .filter(entry -> ModuleUtils.isModuleAnnotation(entry.getKey().getValue(), ANNOTATION_MCP_TOOL))
                .map(entry -> (BMap<?, ?>) entry.getValue())
                .findFirst().orElse(null);
    }

    // The JSON type of a value a header can mirror, or null for any other type.
    private static String headerType(Type type) {
        Type implied = TypeUtils.getImpliedType(type);
        return switch (implied.getTag()) {
            case TypeTags.STRING_TAG, TypeTags.CHAR_STRING_TAG -> "string";
            case TypeTags.BOOLEAN_TAG -> "boolean";
            case TypeTags.INT_TAG, TypeTags.BYTE_TAG, TypeTags.SIGNED8_INT_TAG, TypeTags.SIGNED16_INT_TAG,
                 TypeTags.SIGNED32_INT_TAG, TypeTags.UNSIGNED8_INT_TAG, TypeTags.UNSIGNED16_INT_TAG,
                 TypeTags.UNSIGNED32_INT_TAG -> "integer";
            case TypeTags.UNION_TAG -> commonHeaderType(((UnionType) implied).getMemberTypes());
            case TypeTags.FINITE_TYPE_TAG -> commonHeaderType(((FiniteType) implied).getValueSpace().stream()
                    .map(TypeUtils::getType).toList());
            default -> null;
        };
    }

    private static String commonHeaderType(List<Type> members) {
        String first = headerType(members.getFirst());
        return members.stream().allMatch(member -> Objects.equals(headerType(member), first)) ? first : null;
    }

    private static BMap<?, ?> getParameterAnnotations(RemoteMethodType method, Parameter param) {
        return findMemberAnnotations(method.getAnnotations(), PARAM_ANNOT_PREFIX, param.name)
                instanceof BMap<?, ?> annotations ? annotations : null;
    }

    private static BString getMcpArgumentField(RemoteMethodType method, Parameter param, String field) {
        BMap<?, ?> annotations = getParameterAnnotations(method, param);
        if (annotations == null) {
            return null;
        }
        for (Object key : annotations.getKeys()) {
            if (ModuleUtils.isModuleAnnotation(key.toString(), ANNOTATION_MCP_ARGUMENT)
                    && annotations.get(key) instanceof BMap<?, ?> argument
                    && argument.get(fromString(field)) instanceof BString value) {
                return value;
            }
        }
        return null;
    }

    private enum ParameterKind {
        SESSION, AUTH_CONTEXT, CONTEXT, META, HEADERS, REQUEST, HEADER, ARGUMENT
    }

    // Schema generation and request binding must agree on which parameters the caller supplies.
    private static ParameterKind parameterKind(Parameter param, BMap<?, ?> headerAnnotation) {
        if (isSessionParameter(param)) {
            return ParameterKind.SESSION;
        }
        if (isAuthContextParameter(param)) {
            return ParameterKind.AUTH_CONTEXT;
        }
        if (isContextParameter(param)) {
            return ParameterKind.CONTEXT;
        }
        if (isMetaParameter(param)) {
            return ParameterKind.META;
        }
        if (isHeadersParameter(param)) {
            return ParameterKind.HEADERS;
        }
        if (isRequestParameter(param)) {
            return ParameterKind.REQUEST;
        }
        return headerAnnotation == null ? ParameterKind.ARGUMENT : ParameterKind.HEADER;
    }

    /** Rejects required structured output without a schema before a basic service is attached. */
    public static BError validateStructuredOutput(BObject mcpService) {
        for (RemoteMethodType method : getRemoteMethods(mcpService)) {
            for (Map.Entry<BString, Object> entry : method.getAnnotations().entrySet()) {
                if (!ModuleUtils.isModuleAnnotation(entry.getKey().getValue(), ANNOTATION_MCP_TOOL)) {
                    continue;
                }
                BMap<?, ?> config = (BMap<?, ?>) entry.getValue();
                Object policy = config.get(fromString(STRUCTURED_OUTPUT_FIELD_NAME));
                Object outputSchema = toolSchema(mcpService, method, config, OUTPUT_SCHEMA_FIELD_NAME);
                if (Boolean.TRUE.equals(policy) && outputSchema == null) {
                    return ModuleUtils.createServerError("Tool '" + method.getName()
                            + "' requires structured output, but no output schema is available. "
                            + "Supply an outputSchema or set structuredOutput to false.");
                }
                if (Boolean.FALSE.equals(policy) && config.get(fromString(OUTPUT_SCHEMA_FIELD_NAME)) != null) {
                    return ModuleUtils.createServerError("Tool '" + method.getName()
                            + "' cannot combine structuredOutput: false with an explicit outputSchema.");
                }
            }
        }
        return null;
    }

    /** Returns whether a service has a session parameter that cannot receive nil. */
    public static boolean requiresLegacySession(BObject mcpService) {
        for (RemoteMethodType method : getRemoteMethods(mcpService)) {
            for (Parameter parameter : method.getParameters()) {
                if (isSessionParameter(parameter) && !parameter.type.isNilable()) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Returns whether a service has an 'mcp:AuthContext' parameter that cannot receive nil. */
    public static boolean requiresAuthContext(BObject mcpService) {
        for (RemoteMethodType method : getRemoteMethods(mcpService)) {
            for (Parameter parameter : method.getParameters()) {
                if (isAuthContextParameter(parameter) && !parameter.type.isNilable()) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Returns the scopes declared with '@mcp:Tool' on the tools of a basic service, keyed by tool name.
     * The map is read once when the service is attached and is immutable.
     *
     * @param mcpService The MCP service object.
     * @return           An immutable map of tool name to the scopes the tool requires.
     */
    public static BMap<BString, Object> getToolScopes(BObject mcpService) {
        BMap<BString, Object> toolScopes = ValueCreator.createMapValue(
                TypeCreator.createMapType(TypeCreator.createArrayType(PredefinedTypes.TYPE_STRING)));
        for (RemoteMethodType remoteMethod : getRemoteMethods(mcpService)) {
            remoteMethod.getAnnotations().entrySet().stream()
                    .filter(e -> ModuleUtils.isModuleAnnotation(e.getKey().getValue(), ANNOTATION_MCP_TOOL))
                    .map(e -> ((BMap<?, ?>) e.getValue()).get(fromString(SCOPES_FIELD_NAME)))
                    .filter(BArray.class::isInstance)
                    .findFirst()
                    .ifPresent(scopes -> toolScopes.put(fromString(remoteMethod.getName()), scopes));
        }
        toolScopes.freezeDirect();
        return toolScopes;
    }

    /**
     * Invoke the 'onCallTool' remote method of a Streamable HTTP advanced service. The method's
     * declared parameters are inspected and bound flexibly (CallToolParams, HttpSession, AuthContext,
     * http:Headers, http:Request, and '@http:Header' parameters), mirroring how basic service tools are bound.
     *
     * @param env                    The Ballerina runtime environment.
     * @param mcpService             The MCP service object.
     * @param params                 The CallToolParams for the tool invocation.
     * @param session                The session object (or null).
     * @param headers                The HTTP headers of the request.
     * @param request                The HTTP request.
     * @param headerValues           Header values keyed by lower-cased name, for '@http:Header' binding.
     * @param treatNilableAsOptional Whether a missing header binds a nilable '@http:Header' param to nil.
     * @param authContext            The authenticated caller (or null without an mcp:OAuthProtectedResourceConfig).
     * @return                       Result of remote method invocation, or a binding error.
     */
    public static Object invokeAdvancedOnCallTool(Environment env, BObject mcpService, BMap<?, ?> params,
                                                  Object session, BObject headers, BObject request,
                                                  BMap<?, ?> headerValues, boolean treatNilableAsOptional,
                                                  Object authContext) {
        Optional<RemoteMethodType> method = getRemoteMethod(mcpService, ON_CALL_TOOL_METHOD);
        if (method.isEmpty()) {
            return ModuleUtils.createServerError("Remote method '" + ON_CALL_TOOL_METHOD + "' not found");
        }
        Object argsOrError = buildAdvancedArgs(method.get(), params, session, null, headers, request, headerValues,
                treatNilableAsOptional, authContext);
        if (argsOrError instanceof BError) {
            return argsOrError;
        }
        return env.getRuntime().callMethod(mcpService, ON_CALL_TOOL_METHOD, null, (Object[]) argsOrError);
    }

    /**
     * Invoke the 'onListTools' remote method of a Streamable HTTP advanced service. The method's
     * declared parameters are inspected and bound flexibly (Cursor?, AuthContext, http:Headers, http:Request,
     * and '@http:Header' parameters).
     *
     * @param env                    The Ballerina runtime environment.
     * @param mcpService             The MCP service object.
     * @param cursor                 The cursor of the request (or null for the first page).
     * @param headers                The HTTP headers of the request.
     * @param request                The HTTP request.
     * @param headerValues           Header values keyed by lower-cased name, for '@http:Header' binding.
     * @param treatNilableAsOptional Whether a missing header binds a nilable '@http:Header' param to nil.
     * @param authContext            The authenticated caller (or null without an mcp:OAuthProtectedResourceConfig).
     * @return                       Result of remote method invocation, or a binding error.
     */
    public static Object invokeAdvancedOnListTools(Environment env, BObject mcpService, Object cursor,
                                                   BObject headers, BObject request, BMap<?, ?> headerValues,
                                                   boolean treatNilableAsOptional, Object authContext) {
        Optional<RemoteMethodType> method = getRemoteMethod(mcpService, ON_LIST_TOOLS_METHOD);
        if (method.isEmpty()) {
            return ModuleUtils.createServerError("Remote method '" + ON_LIST_TOOLS_METHOD + "' not found");
        }
        Object argsOrError = buildAdvancedArgs(method.get(), null, null, cursor, headers, request, headerValues,
                treatNilableAsOptional, authContext);
        if (argsOrError instanceof BError) {
            return argsOrError;
        }
        return env.getRuntime().callMethod(mcpService, ON_LIST_TOOLS_METHOD, null, (Object[]) argsOrError);
    }

    /**
     * Lists tool metadata for remote functions in the given MCP service.
     *
     * @param mcpService The MCP service object.
     * @param typed      The type descriptor for the result.
     * @return           Record containing the list of tools.
     */
    public static Object listToolsForRemoteFunctions(BObject mcpService, BTypedesc typed) {
        return listToolsForRemoteFunctions(mcpService, typed, false);
    }

    public static Object listProtocolToolsForRemoteFunctions(BObject mcpService, BTypedesc typed) {
        return listToolsForRemoteFunctions(mcpService, typed, true);
    }

    private static Object listToolsForRemoteFunctions(BObject mcpService, BTypedesc typed,
                                                      boolean includeOutputSchema) {
        RecordType resultRecordType = (RecordType) typed.getDescribingType();
        BMap<BString, Object> result = ValueCreator.createRecordValue(resultRecordType);

        ArrayType toolsArrayType = (ArrayType) resultRecordType.getFields().get(TOOLS_FIELD_NAME).getFieldType();
        BArray tools = ValueCreator.createArrayValue(toolsArrayType);

        for (RemoteMethodType remoteMethod : getRemoteMethods(mcpService)) {
            remoteMethod.getAnnotations().entrySet().stream()
                    .filter(e -> ModuleUtils.isModuleAnnotation(e.getKey().getValue(), ANNOTATION_MCP_TOOL))
                    .findFirst()
                    .ifPresent(annotation -> tools.append(
                            createToolRecord(mcpService, toolsArrayType, remoteMethod,
                                    (BMap<?, ?>) annotation.getValue(), includeOutputSchema)
                    ));
        }
        result.put(fromString(TOOLS_FIELD_NAME), tools);
        return result;
    }

    /**
     * Invokes a remote function (tool) by name with arguments.
     *
     * @param env        The Ballerina runtime environment.
     * @param mcpService The MCP service object.
     * @param params     The parameters for the tool invocation.
     * @param typed      The type descriptor for the result.
     * @return           Record containing the invocation result or an error.
     */
    public static Object callToolForRemoteFunctions(Environment env, BObject mcpService, BMap<?, ?> params,
                                                    Object session, BObject headers, BObject request,
                                                    BMap<?, ?> headerValues, boolean treatNilableAsOptional,
                                                    Object authContext, BObject toolContext, BTypedesc typed) {
        return callToolForRemoteFunctions(env, mcpService, params, session, headers, request, headerValues,
                treatNilableAsOptional, authContext, toolContext, typed, false);
    }

    public static Object callProtocolToolForRemoteFunctions(Environment env, BObject mcpService, BMap<?, ?> params,
                                                            Object session, BObject headers, BObject request,
                                                            BMap<?, ?> headerValues, boolean treatNilableAsOptional,
                                                            Object authContext, BObject toolContext,
                                                            BTypedesc typed) {
        return callToolForRemoteFunctions(env, mcpService, params, session, headers, request, headerValues,
                treatNilableAsOptional, authContext, toolContext, typed, true);
    }

    private static Object callToolForRemoteFunctions(Environment env, BObject mcpService, BMap<?, ?> params,
                                                     Object session, BObject headers, BObject request,
                                                     BMap<?, ?> headerValues, boolean treatNilableAsOptional,
                                                     Object authContext, BObject toolContext, BTypedesc typed,
                                                     boolean structuredResult) {
        BString toolName = (BString) params.get(fromString(NAME_FIELD_NAME));

        // Only '@mcp:Tool' methods are tools, as in listing and scope checks.
        Optional<RemoteMethodType> method = getRemoteMethods(mcpService).stream()
                .filter(rmt -> rmt.getName().equals(toolName.getValue()) && isToolMethod(rmt))
                .findFirst();

        // An unknown tool is a protocol error (INVALID_PARAMS), like a binding failure.
        if (method.isEmpty()) {
            return ModuleUtils.createParameterBindingError("Unknown tool: " + toolName.getValue());
        }

        // Extract metadata from params
        Object meta = params.get(fromString(META_FIELD_NAME));

        Object argsOrError =
                buildArgsForMethod(env, method.get(), (BMap<?, ?>) params.get(fromString(ARGUMENTS_FIELD_NAME)),
                        session, meta, headers, request, headerValues, treatNilableAsOptional, authContext,
                        toolContext);

        // Header binding failures are transport-level and stay protocol errors; anything else is an
        // invalid tool argument, which the spec reports as a tool execution error.
        if (argsOrError instanceof BError bindingError) {
            return isParameterBindingError(bindingError) ? bindingError
                    : createCallToolError(typed, bindingError.getErrorMessage().getValue());
        }

        Object[] args = (Object[]) argsOrError;
        Object toolResult = env.getRuntime().callMethod(mcpService, toolName.getValue(), null, args);
        // A tool asking for a step-up is answered with a 403 challenge, not a tool execution error.
        if (toolResult instanceof BError toolError && isInsufficientScopeError(toolError)) {
            return toolError;
        }
        if (isMcpType(TypeUtils.getType(toolResult), INPUT_REQUIRED_RESULT_TYPE_NAME)) {
            return toolResult;
        }
        if (structuredResult && isStructuredOutputEnabled(mcpService, method.get())) {
            return createStructuredCallToolResult(typed, toolResult);
        }
        return createCallToolResult(typed, toolResult);
    }

    /**
     * Adds an MCP service to the dispatcher service by storing it in a private field.
     *
     * @param dispatcherService The dispatcher service object.
     * @param mcpService        The MCP service object to store.
     * @return                  null if successful, error otherwise.
     */
    public static Object addMcpServiceToDispatcher(BObject dispatcherService, BObject mcpService) {
        try {
            dispatcherService.addNativeData(MCP_SERVICE_FIELD, mcpService);
            return null;
        } catch (Exception e) {
            return ModuleUtils.createError("Failed to add MCP service to dispatcher: " + e.getMessage());
        }
    }

    /**
     * Retrieves the MCP service from the dispatcher service.
     *
     * @param dispatcherService The dispatcher service object.
     * @return                  The MCP service object or an error if not found.
     */
    public static Object getMcpServiceFromDispatcher(BObject dispatcherService) {
        try {
            Object mcpService = dispatcherService.getNativeData(MCP_SERVICE_FIELD);
            if (mcpService == null) {
                return ModuleUtils.createError("MCP service is not available");
            }
            return mcpService;
        } catch (Exception e) {
            return ModuleUtils.createError("MCP service is not available");
        }
    }

    private static List<RemoteMethodType> getRemoteMethods(BObject mcpService) {
        ServiceType serviceType = (ServiceType) mcpService.getOriginalType();
        return List.of(serviceType.getRemoteMethods());
    }

    private static Optional<RemoteMethodType> getRemoteMethod(BObject mcpService, String name) {
        return getRemoteMethods(mcpService).stream()
                .filter(rmt -> rmt.getName().equals(name))
                .findFirst();
    }

    /**
     * Builds the argument array for an advanced service remote method by inspecting its declared parameters
     * and injecting the matching value. 'methodParams' is the CallToolParams of 'onCallTool'.
     */
    private static Object buildAdvancedArgs(RemoteMethodType method, Object methodParams, Object session,
                                            Object cursor, Object headers, Object request, BMap<?, ?> headerValues,
                                            boolean treatNilableAsOptional, Object authContext) {
        List<Parameter> params = List.of(method.getParameters());
        Object[] args = new Object[params.size()];
        for (int i = 0; i < params.size(); i++) {
            Parameter param = params.get(i);
            BMap<?, ?> headerAnnotation = getHeaderAnnotation(method, param);

            if (isCallToolParamsParameter(param)) {
                args[i] = methodParams;
            } else if (isSessionParameter(param)) {
                if (session == null && !param.type.isNilable()) {
                    return createSessionRequiredError();
                }
                args[i] = session;
            } else if (isAuthContextParameter(param)) {
                args[i] = authContext;
            } else if (isHeadersParameter(param)) {
                args[i] = headers;
            } else if (isRequestParameter(param)) {
                args[i] = request;
            } else if (headerAnnotation != null) {
                Object headerValueOrError = bindHeaderParam(param, headerAnnotation, headerValues,
                        treatNilableAsOptional);
                if (headerValueOrError instanceof BError) {
                    return headerValueOrError;
                }
                args[i] = headerValueOrError;
            } else if (isCursorParameter(param)) {
                args[i] = cursor;
            } else {
                // The compiler plugin rejects any other parameter shape; guard defensively.
                return ModuleUtils.createError("Unsupported parameter '" + param.name + "' in method '"
                        + method.getName() + "'");
            }
        }
        return args;
    }

    private static boolean isCallToolParamsParameter(Parameter param) {
        return isParameterOfType(param, MCP_PACKAGE_NAME, CALL_TOOL_PARAMS_TYPE_NAME);
    }

    private static BMap<BString, Object> createToolRecord(BObject mcpService, ArrayType toolsArrayType,
                                                          RemoteMethodType remoteMethod,
                                                          BMap<?, ?> annotationValue,
                                                          boolean includeOutputSchema) {
        RecordType toolRecordType = (RecordType) TypeUtils.getImpliedType(toolsArrayType.getElementType());
        BMap<BString, Object> tool = ValueCreator.createRecordValue(toolRecordType);

        tool.put(fromString(NAME_FIELD_NAME), fromString(remoteMethod.getName()));
        tool.put(fromString(DESCRIPTION_FIELD_NAME), annotationValue.get(fromString(DESCRIPTION_FIELD_NAME)));
        tool.put(fromString(INPUT_SCHEMA_FIELD_NAME),
                toolSchema(mcpService, remoteMethod, annotationValue, SCHEMA_FIELD_NAME));
        if (includeOutputSchema && isStructuredOutputEnabled(mcpService, remoteMethod, annotationValue)) {
            Object outputSchema = toolSchema(mcpService, remoteMethod, annotationValue, OUTPUT_SCHEMA_FIELD_NAME);
            if (outputSchema != null) {
                tool.put(fromString(OUTPUT_SCHEMA_FIELD_NAME), outputSchema);
            }
        }
        return tool;
    }

    private static boolean isToolMethod(RemoteMethodType method) {
        return method.getAnnotations().entrySet().stream()
                .anyMatch(entry -> ModuleUtils.isModuleAnnotation(entry.getKey().getValue(), ANNOTATION_MCP_TOOL));
    }

    private static boolean isStructuredOutputEnabled(BObject mcpService, RemoteMethodType method) {
        BMap<?, ?> config = getToolAnnotation(method);
        return config != null && isStructuredOutputEnabled(mcpService, method, config);
    }

    private static boolean isStructuredOutputEnabled(BObject mcpService, RemoteMethodType method,
                                                     BMap<?, ?> annotationValue) {
        Object enabled = annotationValue.get(fromString(STRUCTURED_OUTPUT_FIELD_NAME));
        return !Boolean.FALSE.equals(enabled)
                && toolSchema(mcpService, method, annotationValue, OUTPUT_SCHEMA_FIELD_NAME) != null;
    }

    private static Object buildArgsForMethod(Environment env, RemoteMethodType method, BMap<?, ?> arguments,
                                             Object session, Object meta, Object headers, Object request,
                                             BMap<?, ?> headerValues, boolean treatNilableAsOptional,
                                             Object authContext, BObject toolContext) {
        List<Parameter> params = List.of(method.getParameters());
        Object[] args = new Object[params.size()];
        for (int i = 0; i < params.size(); i++) {
            Parameter param = params.get(i);
            BMap<?, ?> headerAnnotation = getHeaderAnnotation(method, param);

            Object value = switch (parameterKind(param, headerAnnotation)) {
                case SESSION -> session == null && !param.type.isNilable() ? createSessionRequiredError() : session;
                case AUTH_CONTEXT -> authContext;
                case CONTEXT -> toolContext;
                case META -> meta;
                case HEADERS -> headers;
                case REQUEST -> request;
                case HEADER -> bindHeaderParam(param, headerAnnotation, headerValues,
                        treatNilableAsOptional);
                case ARGUMENT -> bindToolArgument(env, method, param, arguments, args, i);
            };
            if (value instanceof BError) {
                return value;
            }
            args[i] = value;
        }
        return args;
    }

    private static Object bindToolArgument(Environment env, RemoteMethodType method, Parameter param,
                                           BMap<?, ?> arguments, Object[] args, int index) {
        String paramName = IdentifierUtils.decodeIdentifier(param.name);
        BString argumentKey = fromString(paramName);
        boolean isPresent = arguments != null && arguments.containsKey(argumentKey);
        // Default expressions can depend on the already-bound preceding arguments.
        if (!isPresent && param.isDefault) {
            return getDefaultParameterValue(env, method, param, Arrays.copyOf(args, index));
        }
        Object argValue = isPresent ? arguments.get(argumentKey) : null;
        if (argValue == null && !param.type.isNilable()) {
            return ModuleUtils.createError(isPresent
                    ? "invalid value for argument '" + paramName + "': expected a value, found null"
                    : "missing required argument '" + paramName + "'");
        }
        return convertArgument(argValue, param.type, paramName);
    }

    private static Object getDefaultParameterValue(Environment env, RemoteMethodType method, Parameter parameter,
                                                    Object[] precedingArgs) {
        return env.getRuntime().callFunction(method.getType().getPackage(), parameter.defaultFunctionName, null,
                precedingArgs);
    }

    private static Object convertArgument(Object argValue, Type targetType, String paramName) {
        if (argValue == null) {
            return null;
        }
        try {
            return ValueUtils.convert(argValue, targetType);
        } catch (BError e) {
            return ModuleUtils.createError(
                    "invalid value for argument '" + paramName + "': " + describeConversionFailure(e));
        }
    }

    private static boolean isParameterOfType(Parameter param, String moduleName, String typeName) {
        Type paramType = param.type;
        return paramType.getPackage() != null
                && moduleName.equals(paramType.getPackage().getName())
                && typeName.equals(paramType.getName());
    }

    private static boolean isSessionParameter(Parameter param) {
        // HttpSession is commonly declared nilable, so look through the union as well.
        return isMcpType(param.type, SESSION_TYPE_NAME);
    }

    private static boolean isAuthContextParameter(Parameter param) {
        // AuthContext is commonly declared nilable, so look through the union as well.
        return isMcpType(param.type, AUTH_CONTEXT_TYPE_NAME);
    }

    private static boolean isContextParameter(Parameter param) {
        return isMcpType(param.type, CONTEXT_TYPE_NAME);
    }

    private static boolean isMcpType(Type type, String typeName) {
        Type impliedType = TypeUtils.getImpliedType(type);
        if (impliedType != type) {
            return isMcpType(impliedType, typeName);
        }
        if (type instanceof UnionType unionType) {
            return unionType.getMemberTypes().stream().anyMatch(member -> isMcpType(member, typeName));
        }
        return type.getPackage() != null
                && MCP_PACKAGE_NAME.equals(type.getPackage().getName())
                && typeName.equals(type.getName());
    }

    private static boolean isInsufficientScopeError(BError error) {
        return INSUFFICIENT_SCOPE_ERROR.equals(error.getType().getName());
    }

    // 'mcp:Cursor' is a string alias, so a 'Cursor?' parameter is recognised by its nilable string shape.
    private static boolean isCursorParameter(Parameter param) {
        if (!(TypeUtils.getImpliedType(param.type) instanceof UnionType unionType)) {
            return false;
        }
        List<Type> nonNilMembers = unionType.getMemberTypes().stream()
                .map(TypeUtils::getImpliedType)
                .filter(member -> member.getTag() != TypeTags.NULL_TAG)
                .toList();
        return nonNilMembers.size() == 1 && nonNilMembers.get(0).getTag() == TypeTags.STRING_TAG;
    }

    private static boolean isHeadersParameter(Parameter param) {
        return isParameterOfType(param, HTTP_PACKAGE_NAME, HEADERS_TYPE_NAME);
    }

    private static boolean isRequestParameter(Parameter param) {
        return isParameterOfType(param, HTTP_PACKAGE_NAME, REQUEST_TYPE_NAME);
    }

    /**
     * Returns the value of the '@http:Header' annotation attached to the given parameter, or null if the parameter is
     * not annotated with it.
     */
    private static BMap<?, ?> getHeaderAnnotation(RemoteMethodType method, Parameter param) {
        BMap<?, ?> annotationMap = getParameterAnnotations(method, param);
        if (annotationMap == null) {
            return null;
        }
        Object headerAnnotation = findHttpHeaderAnnotation(annotationMap);
        if (headerAnnotation == null) {
            return null;
        }
        return headerAnnotation instanceof BMap<?, ?> headerAnnotationMap
                ? headerAnnotationMap : ValueCreator.createMapValue();
    }

    /**
     * Finds the annotations of a parameter or record field. Annotation keys hold the name as spelled in the source
     * ('x\-trace') while runtime names are encoded, so both are compared in their plain form.
     */
    private static Object findMemberAnnotations(BMap<BString, Object> annotations, String prefix, String name) {
        String plainName = IdentifierUtils.decodeIdentifier(name);
        for (Map.Entry<BString, Object> entry : annotations.entrySet()) {
            String key = entry.getKey().getValue();
            if (key.startsWith(prefix) && plainName.equals(IdentifierUtils.decodeIdentifier(
                    IdentifierUtils.unescapeBallerina(key.substring(prefix.length()))))) {
                return entry.getValue();
            }
        }
        return null;
    }

    /**
     * Finds the 'ballerina/http:<version>:Header' entry in an annotation map without depending on the exact module
     * version segment of the key.
     */
    private static Object findHttpHeaderAnnotation(BMap<?, ?> annotationMap) {
        String httpPrefix = BALLERINA_ORG + ORG_SEPARATOR + HTTP_PACKAGE_NAME + COLON;
        for (Object key : annotationMap.getKeys()) {
            String keyName = key.toString();
            if (keyName.startsWith(httpPrefix) && keyName.endsWith(COLON + HEADER_ANNOTATION_NAME)) {
                return annotationMap.get(key);
            }
        }
        return null;
    }

    /**
     * Binds the value of an HTTP header (or a record of headers) to a '@http:Header' annotated parameter, mirroring the
     * semantics of '@http:Header' on http resources.
     */
    private static Object bindHeaderParam(Parameter param, BMap<?, ?> annotation, BMap<?, ?> headerValues,
                                          boolean treatNilableAsOptional) {
        Type paramType = param.type;
        boolean readonlyParam = TypeUtils.getReferredType(paramType).getTag() == TypeTags.INTERSECTION_TAG;
        Type effectiveType = TypeUtils.getImpliedType(paramType);
        boolean nilable = false;
        if (effectiveType instanceof UnionType unionType) {
            List<Type> nonNilMembers = new ArrayList<>();
            for (Type member : unionType.getMemberTypes()) {
                if (member.getTag() == TypeTags.NULL_TAG) {
                    nilable = true;
                } else {
                    if (TypeUtils.getReferredType(member).getTag() == TypeTags.INTERSECTION_TAG) {
                        readonlyParam = true;
                    }
                    nonNilMembers.add(TypeUtils.getImpliedType(member));
                }
            }
            // A single non-nil member is bound directly; multiple members (enums and other
            // finite string unions) keep the union and rely on value conversion to validate
            if (nonNilMembers.size() == 1) {
                effectiveType = nonNilMembers.getFirst();
            }
        }

        if (effectiveType instanceof RecordType recordType) {
            return bindHeaderRecord(recordType, nilable, headerValues, treatNilableAsOptional, readonlyParam);
        }

        Object nameValue = annotation.get(fromString(ANNOTATION_NAME_FIELD));
        String headerName = nameValue instanceof BString headerNameValue
                ? headerNameValue.getValue() : IdentifierUtils.decodeIdentifier(param.name);
        return bindSingleHeader(effectiveType, headerName, nilable, headerValues, treatNilableAsOptional,
                readonlyParam);
    }

    private static Object bindSingleHeader(Type type, String headerName, boolean nilable, BMap<?, ?> headerValues,
                                           boolean treatNilableAsOptional, boolean readonlyValue) {
        Object values = headerValues.get(fromString(headerName.toLowerCase(Locale.ROOT)));
        if (values == null || ((BArray) values).getLength() == 0) {
            if (nilable && treatNilableAsOptional) {
                return null;
            }
            return ModuleUtils.createParameterBindingError("no header value found for '" + headerName + "'");
        }
        BArray headerValueArray = (BArray) values;
        try {
            if (TypeUtils.getImpliedType(type) instanceof ArrayType arrayType) {
                // Build into a mutable array (the declared one may be readonly) and freeze after
                Type elementType = arrayType.getElementType();
                BArray boundValues = ValueCreator.createArrayValue(
                        TypeCreator.createArrayType(TypeUtils.getImpliedType(elementType)));
                for (int i = 0; i < headerValueArray.getLength(); i++) {
                    boundValues.append(convertHeaderValue(elementType,
                            headerValueArray.getBString(i).getValue()));
                }
                if (readonlyValue) {
                    boundValues.freezeDirect();
                }
                return boundValues;
            }
            return convertHeaderValue(type, headerValueArray.getBString(0).getValue());
        } catch (NumberFormatException | BError e) {
            return ModuleUtils.createParameterBindingError(
                    "header binding failed for parameter '" + headerName + "'");
        }
    }

    private static Object convertHeaderValue(Type targetType, String value) {
        int typeTag = TypeUtils.getImpliedType(targetType).getTag();
        return switch (typeTag) {
            case TypeTags.STRING_TAG -> fromString(value);
            case TypeTags.INT_TAG -> Long.parseLong(value);
            case TypeTags.FLOAT_TAG -> Double.parseDouble(value);
            case TypeTags.DECIMAL_TAG -> ValueCreator.createDecimalValue(value);
            case TypeTags.BOOLEAN_TAG -> Boolean.parseBoolean(value);
            // Finite types, enums, and other string-constant unions: conversion both casts
            // and validates that the header value is a member of the type
            default -> ValueUtils.convert(fromString(value), targetType);
        };
    }

    private static Object bindHeaderRecord(RecordType recordType, boolean nilableRecord, BMap<?, ?> headerValues,
                                           boolean treatNilableAsOptional, boolean readonlyRecord) {
        // For readonly records, populate a plain mutable map and convert to the readonly
        // record type at the end (the readonly record type cannot be mutated field by field)
        BMap<BString, Object> recordValue = readonlyRecord
                ? ValueCreator.createMapValue()
                : ValueCreator.createRecordValue(recordType);
        BMap<BString, Object> recordAnnotations = recordType.getAnnotations();
        for (Map.Entry<String, Field> entry : recordType.getFields().entrySet()) {
            String fieldName = entry.getKey();
            Field field = entry.getValue();
            boolean optionalField = SymbolFlags.isFlagOn(field.getFlags(), SymbolFlags.OPTIONAL);

            // A field-level '@http:Header {name: ...}' annotation overrides the header name
            String headerName = IdentifierUtils.decodeIdentifier(fieldName);
            if (recordAnnotations != null) {
                Object fieldAnnotations = findMemberAnnotations(recordAnnotations, FIELD_ANNOT_PREFIX, fieldName);
                if (fieldAnnotations instanceof BMap<?, ?> fieldAnnotationMap
                        && findHttpHeaderAnnotation(fieldAnnotationMap) instanceof BMap<?, ?> headerAnnotationMap) {
                    Object nameValue = headerAnnotationMap.get(fromString(ANNOTATION_NAME_FIELD));
                    if (nameValue instanceof BString headerNameValue) {
                        headerName = headerNameValue.getValue();
                    }
                }
            }

            Type fieldType = TypeUtils.getImpliedType(field.getFieldType());
            boolean nilable = false;
            if (fieldType instanceof UnionType unionType) {
                List<Type> nonNilMembers = new ArrayList<>();
                for (Type member : unionType.getMemberTypes()) {
                    if (member.getTag() == TypeTags.NULL_TAG) {
                        nilable = true;
                    } else {
                        nonNilMembers.add(TypeUtils.getImpliedType(member));
                    }
                }
                if (nonNilMembers.size() == 1) {
                    fieldType = nonNilMembers.get(0);
                }
            }

            Object values = headerValues.get(fromString(headerName.toLowerCase(Locale.ROOT)));
            if (values == null || ((BArray) values).getLength() == 0) {
                if (optionalField) {
                    continue;
                }
                if (nilable && treatNilableAsOptional) {
                    recordValue.put(fromString(fieldName), null);
                    continue;
                }
                // Consistent with http: a nilable header record binds to nil when a
                // required header is missing, instead of failing the request
                if (nilableRecord && treatNilableAsOptional) {
                    return null;
                }
                return ModuleUtils.createParameterBindingError("no header value found for '" + headerName + "'");
            }

            Object boundValue = bindSingleHeader(fieldType, headerName, nilable, headerValues,
                    treatNilableAsOptional, false);
            if (boundValue instanceof BError) {
                return boundValue;
            }
            recordValue.put(fromString(fieldName), boundValue);
        }
        if (readonlyRecord) {
            try {
                return ValueUtils.convert(recordValue, recordType);
            } catch (BError e) {
                return ModuleUtils.createParameterBindingError("header binding failed for record of headers");
            }
        }
        return recordValue;
    }

    private static boolean isMetaParameter(Parameter param) {
        Type paramType = param.type;

        // Direct Meta type check
        if (paramType.getPackage() != null
                && MCP_PACKAGE_NAME.equals(paramType.getPackage().getName())
                && META_TYPE_NAME.equals(paramType.getName())) {
            return true;
        }

        // Check if it is an optional request metadata type (mcp:RequestMeta?).
        if (paramType instanceof UnionType unionType) {
            return unionType.getMemberTypes().stream()
                    .anyMatch(type -> type.getPackage() != null
                            && MCP_PACKAGE_NAME.equals(type.getPackage().getName())
                            && META_TYPE_NAME.equals(type.getName()));
        }

        return false;
    }

    private static String stringifyToolResult(Object result) {
        if (result instanceof BError error) {
            return errorMessage(error);
        }
        if (result instanceof BString || result instanceof String) {
            return result.toString();
        }
        try {
            return StringUtils.getJsonString(result);
        } catch (BError notJson) {
            // Only reachable for values outside anydata, which have no JSON form.
            return result.toString();
        }
    }

    /**
     * Panics and runtime errors carry the type reference as the message and the readable text in the
     * 'message' detail field, so prefer the detail when it is present.
     */
    private static String errorMessage(BError error) {
        if (error.getDetails() instanceof BMap<?, ?> details) {
            Object detailMessage = details.get(fromString(MESSAGE_FIELD_NAME));
            if (detailMessage != null) {
                return detailMessage.toString();
            }
        }
        return error.getErrorMessage().getValue();
    }

    /**
     * Strips the internal source type a conversion failure is prefixed with, keeping the reasons
     * that follow it flattened onto a single line. Falls back to the message when there are none.
     */
    private static String describeConversionFailure(BError error) {
        String message = errorMessage(error);
        Matcher matcher = CONVERSION_FAILURE_PREFIX.matcher(message);
        if (!matcher.find()) {
            return message;
        }
        String reasons = Arrays.stream(message.substring(matcher.end()).split("\\R"))
                .map(String::strip)
                .filter(reason -> !reason.isEmpty())
                .collect(Collectors.joining("; "));
        return reasons.isEmpty() ? message : reasons;
    }

    private static boolean isParameterBindingError(BError error) {
        String errorType = error.getType().getName();
        return PARAMETER_BINDING_ERROR.equals(errorType) || SESSION_REQUIRED_ERROR.equals(errorType);
    }

    // In AUTO mode a request without a session header carries no session, which a tool
    // declaring a non-nilable session parameter cannot run without.
    private static BError createSessionRequiredError() {
        return ErrorCreator.createError(ModuleUtils.getModule(), SESSION_REQUIRED_ERROR,
                fromString("Missing session ID header"), null, null);
    }

    private static Object createCallToolError(BTypedesc typed, String message) {
        Object result = createCallToolResult(typed, message);
        if (result instanceof BMap<?, ?> callToolResult) {
            ((BMap<BString, Object>) callToolResult).put(fromString(IS_ERROR_FIELD_NAME), true);
        }
        return result;
    }

    private static Object createStructuredCallToolResult(BTypedesc typed, Object result) {
        Object callToolResult = createCallToolResult(typed, result);
        if (result instanceof BError || !(callToolResult instanceof BMap<?, ?> resultRecord)) {
            return callToolResult;
        }
        try {
            Object structuredContent = ValueUtils.convert(result, PredefinedTypes.TYPE_JSON);
            ((BMap<BString, Object>) resultRecord).put(fromString(STRUCTURED_CONTENT_FIELD_NAME), structuredContent);
            return resultRecord;
        } catch (BError conversionError) {
            return createCallToolError(typed,
                    "Tool result cannot be represented as structured JSON: " + errorMessage(conversionError));
        }
    }

    private static Object createCallToolResult(BTypedesc typed, Object result) {
        RecordType resultRecordType = (RecordType) typed.getDescribingType();
        BMap<BString, Object> callToolResult = ValueCreator.createRecordValue(resultRecordType);

        ArrayType contentArrayType = (ArrayType) resultRecordType.getFields().get(CONTENT_FIELD_NAME).getFieldType();
        BArray contentArray = ValueCreator.createArrayValue(contentArrayType);

        Type contentElementType = TypeUtils.getImpliedType(contentArrayType.getElementType());
        if (!(contentElementType instanceof UnionType contentUnionType)) {
            return ModuleUtils.createError(
                    "Expected content element type to be a union type, but found: "
                            + contentElementType.getClass().getName());
        }
        Optional<Type> textContentTypeOpt = contentUnionType.getMemberTypes().stream()
                .filter(type -> TYPE_TEXT_CONTENT.equals(type.getName()))
                .findFirst();
        if (textContentTypeOpt.isEmpty()) {
            return ModuleUtils
                    .createError("No member type named 'TextContent' found in content union type.");
        }
        if (result != null) {
            RecordType textContentRecordType = (RecordType) TypeUtils.getImpliedType(textContentTypeOpt.get());
            BMap<BString, Object> textContent = ValueCreator.createRecordValue(textContentRecordType);
            textContent.put(fromString(TYPE_FIELD_NAME), fromString(TEXT_VALUE_NAME));
            textContent.put(fromString(TEXT_FIELD_NAME), fromString(stringifyToolResult(result)));
            contentArray.append(textContent);
        }

        callToolResult.put(fromString(CONTENT_FIELD_NAME), contentArray);
        if (result instanceof BError) {
            callToolResult.put(fromString(IS_ERROR_FIELD_NAME), true);
        }
        return callToolResult;
    }
}
