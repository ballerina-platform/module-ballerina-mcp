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

import ballerina/jsonschema;

# Generates a tool input schema from the record of its arguments. Called from code the compiler plugin generates.
#
# + arguments - The record type of the tool's arguments
# + descriptions - Argument descriptions from the function's doc comment
# + headers - `Mcp-Param-*` header names of `@mcp:Argument` arguments
# + return - The input schema
public isolated function __toolInputSchema(typedesc<anydata> arguments, map<string> descriptions,
        map<string> headers) returns InputSchema {
    map<json> schema = checkpanic jsonschema:generate(arguments, includeSchemaUri = false, inlineRefs = true);
    json properties = schema["properties"];
    if properties is map<json> {
        foreach [string, string] [name, description] in descriptions.entries() {
            json property = properties[name];
            if property is map<json> {
                properties[name] = withDescription(property, description);
            }
        }
        foreach [string, string] [name, header] in headers.entries() {
            json property = properties[name];
            if property is map<json> {
                property["x-mcp-header"] = header;
            }
        }
    }
    return checkpanic schema.cloneWithType();
}

# Generates a tool output schema from its successful return type. Called from code the compiler plugin generates.
#
# + output - The successful return type
# + return - The output schema
public isolated function __toolOutputSchema(typedesc<anydata> output) returns OutputSchema {
    map<json> schema = checkpanic jsonschema:generate(output, includeSchemaUri = false, inlineRefs = true);
    return checkpanic schema.cloneWithType();
}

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
