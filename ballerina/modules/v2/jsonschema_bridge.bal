// Copyright (c) 2026 WSO2 LLC (http://www.wso2.com).
//
// WSO2 LLC. licenses this file to you under the Apache License,
// Version 2.0 (the "License"); you may not use this file except
// in compliance with the License.
// You may obtain a copy of the License at
//
// http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing,
// software distributed under the License is distributed on an
// "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
// KIND, either express or implied.  See the License for the
// specific language governing permissions and limitations
// under the License.

import ballerina/jballerina.java;
import ballerina/jsonschema;

# The types a tool's schemas are generated from.
type ToolTypes record {|
    # The tool name
    string name;
    # The record of its arguments, absent when the annotation supplies the input schema
    typedesc<anydata> arguments?;
    # The type of its successful results, absent when it has no structured output to describe
    typedesc<anydata> output?;
    # `Mcp-Param-*` header names of `@mcp:Argument` arguments
    map<string> headers;
    # Argument descriptions
    map<string> descriptions;
|};

# Schemas generated for a tool.
type GeneratedSchemas record {|
    # The input schema
    InputSchema schema?;
    # The output schema
    OutputSchema outputSchema?;
|};

# Generates the schemas the tool annotations of a service leave out, from its remote methods' types.
#
# + mcpService - The service
# + return - An error when a tool's types can't be described
isolated function generateToolSchemas(StreamableHttpService mcpService) returns Error? {
    map<GeneratedSchemas> generated = {};
    foreach ToolTypes tool in check toolTypes(mcpService) {
        GeneratedSchemas schemas = {};
        typedesc<anydata>? arguments = tool.arguments;
        if arguments is typedesc<anydata> {
            map<json> schema = check generateSchema(tool.name, arguments);
            json properties = schema["properties"];
            if properties is map<json> {
                foreach [string, string] [name, description] in tool.descriptions.entries() {
                    json property = properties[name];
                    if property is map<json> {
                        properties[name] = withDescription(property, description);
                    }
                }
                foreach [string, string] [name, header] in tool.headers.entries() {
                    json property = properties[name];
                    if property is map<json> {
                        if !property.hasKey("type") {
                            check addLiteralHeaderType(property, tool.name, name);
                        }
                        property["x-mcp-header"] = header;
                    }
                }
            }
            InputSchema|error input = schema.cloneWithType();
            if input is error {
                return invalidSchemaError(tool.name, input);
            }
            schemas.schema = input;
        }
        typedesc<anydata>? output = tool.output;
        if output is typedesc<anydata> {
            // Results jsonschema can't describe, such as xml, stay unstructured.
            map<json>|error generatedOutput = jsonschema:generate(output, includeSchemaUri = false, inlineRefs = true);
            if generatedOutput is map<json> {
                OutputSchema|error outputSchema = generatedOutput.cloneWithType();
                if outputSchema is error {
                    return invalidSchemaError(tool.name, outputSchema);
                }
                schemas.outputSchema = outputSchema;
            }
        }
        generated[tool.name] = schemas;
    }
    setGeneratedSchemas(mcpService, generated.cloneReadOnly());
}

// JSON Schema permits enum and const without a type. A mirrored header requires an explicit scalar type.
isolated function addLiteralHeaderType(map<json> property, string toolName, string argumentName) returns Error? {
    json literals = property["enum"] ?: [property["const"]];
    readonly & json values = literals.cloneReadOnly();
    if values is string[] {
        property["type"] = "string";
    } else if values is int[] {
        property["type"] = "integer";
    } else if values is boolean[] {
        property["type"] = "boolean";
    } else {
        return error ServerError(string `Cannot determine the header type of '${argumentName}' in tool '${toolName}'`);
    }
}

isolated function generateSchema(string toolName, typedesc<anydata> 'type) returns map<json>|Error {
    map<json>|error schema = jsonschema:generate('type, includeSchemaUri = false, inlineRefs = true);
    if schema is error {
        return error ServerError(string `Failed to generate a schema for tool '${toolName}': ${schema.message()}`);
    }
    return schema;
}

isolated function invalidSchemaError(string toolName, error cause) returns Error =>
    error ServerError(string `Invalid schema generated for tool '${toolName}': ${cause.message()}`);

// The argument's own description comes first and replaces the one of its type.
isolated function withDescription(map<json> schema, string description) returns map<json> {
    map<json> described = {description};
    foreach [string, json] [key, value] in schema.entries() {
        if key != "description" {
            described[key] = value;
        }
    }
    return described;
}

isolated function toolTypes(StreamableHttpService mcpService, typedesc<ToolTypes> t = ToolTypes)
        returns ToolTypes[]|Error = @java:Method {
    'class: "io.ballerina.stdlib.mcp.v2.McpServiceMethodHelper"
} external;

isolated function setGeneratedSchemas(StreamableHttpService mcpService, readonly & map<GeneratedSchemas> schemas)
        = @java:Method {
    'class: "io.ballerina.stdlib.mcp.v2.McpServiceMethodHelper"
} external;
