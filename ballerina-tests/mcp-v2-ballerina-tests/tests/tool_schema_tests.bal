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
// KIND, either express or implied. See the License for the
// specific language governing permissions and limitations
// under the License.

import ballerina/http;
import ballerina/mcp.v2 as mcpv2;
import ballerina/test;

# An order.
type SchemaOrder record {|
    # The order lines
    SchemaLine[] lines;
|};

# An order line.
type SchemaLine record {|
    # The item code
    string code;
|};

type SchemaTree record {|
    string name;
    SchemaTree[] children;
|};

type OptionalName string?;

enum SchemaCity {
    NEW_YORK = "New York, NY",
    LOS_ANGELES = "Los Angeles: CA"
}

type Wide0 record {| int x; |};
type Wide1 record {| Wide0 a; Wide0 b; Wide0 c; Wide0 d; |};
type Wide2 record {| Wide1 a; Wide1 b; Wide1 c; Wide1 d; |};
type Wide3 record {| Wide2 a; Wide2 b; Wide2 c; Wide2 d; |};
type Wide4 record {| Wide3 a; Wide3 b; Wide3 c; Wide3 d; |};
type Wide5 record {| Wide4 a; Wide4 b; Wide4 c; Wide4 d; |};
type Wide6 record {| Wide5 a; Wide5 b; Wide5 c; Wide5 d; |};

type SpelledHeaders record {|
    @http:Header {name: "X-Cell"}
    string? 'cell\u{2D}id;
|};

type EscapedHeaders record {|
    @http:Header {name: "X-Zone"}
    string? 'zone\-id;
    string? 'x\-area;
|};

class SchemaThing {
    string name = "x";
}

@mcpv2:StreamableHttpServiceConfig {info: {name: "tool-schemas", version: "1.0.0"}}
isolated service mcpv2:StreamableHttpService /schemas on new mcpv2:StreamableHttpListener(8795) {

    # Places an order.
    #
    # + 'order - The order to place
    # + return - The order
    remote isolated function place(SchemaOrder 'order) returns SchemaOrder => 'order;

    remote isolated function deleteFile(string path, mcpv2:Context context)
            returns string|mcpv2:InputRequiredResult => path;

    remote isolated function locate(string street, string city, string country, int zip) returns string => city;

    remote isolated function viaAlias(OptionalName userName) returns string => userName ?: "anonymous";

    remote isolated function quote(string 'a\"b, string 'c\\d) returns string => 'a\"b + 'c\\d;

    remote isolated function escapedHeader(
            @mcpv2:Argument {headerName: "Region", description: "Region code"} string 'a\\b) returns string => 'a\\b;

    # Lists the items.
    #
    # + 'limit - The maximum number of items
    # + return - The count
    remote isolated function listItems(int 'limit) returns int => 'limit;

    # Finds a city.
    #
    # + city - The city, as "Name, ST" or {Name: ST}
    # + return - The city
    remote isolated function find(SchemaCity city) returns SchemaCity => city;

    remote isolated function literalHeaders(@mcpv2:Argument {headerName: "City"} SchemaCity city,
            @mcpv2:Argument {headerName: "Level"} 1|2 level,
            @mcpv2:Argument {headerName: "Enabled"} true enabled) returns string => city;

    remote isolated function unionHeaders(@mcpv2:Argument {headerName: "Zone"} string:Char|"global" zone,
            @mcpv2:Argument {headerName: "Size"} int:Signed8|int:Unsigned16 size) returns string => zone;

    remote isolated function httpHeaders(@http:Header {name: "X-Trace"} string? 'trace\-id,
            @http:Header string? 'x\-span, @http:Header EscapedHeaders zones, string q) returns string =>
        string `${'trace\-id ?: "none"},${'x\-span ?: "none"},${zones.'zone\-id ?: "none"},${
            zones.'x\-area ?: "none"}`;

    # Takes names that spell a character in different ways.
    #
    # + zip\u{2D}code - Postal code
    # + from - Sender
    remote isolated function spelledNames(@http:Header {name: "X-Trace"} string? 'trace\u{2D}id,
            @http:Header string? 'x\_span, @http:Header SpelledHeaders cells, string 'zip\u{2D}code,
            string 'from) returns string =>
        string `${'trace\u{2D}id ?: "none"},${'x\_span ?: "none"},${cells.'cell\u{2D}id ?: "none"}`;

    remote isolated function wide(Wide6 value, @mcpv2:Argument {headerName: "City"} SchemaCity city) returns string
        => city;

    remote isolated function count(SchemaTree tree) returns SchemaTree => tree;

    remote isolated function retAny() returns any => "x";

    remote isolated function retObject() returns SchemaThing|error => new;

    remote isolated function retHttpResponse() returns http:Response => new;

    remote isolated function retStream() returns stream<int, error?> => [1].toStream();

    remote isolated function retXml() returns xml => xml `<p/>`;
}

isolated function schemaTools() returns map<mcpv2:ToolDefinition>|error {
    mcpv2:StreamableHttpClient schemaClient = check new ("http://localhost:8795/schemas");
    _ = check schemaClient->connect({name: "schema-client", version: "1.0.0"});
    mcpv2:ListToolsResult result = check schemaClient->listTools();
    return map from mcpv2:ToolDefinition tool in result.tools select [tool.name, tool];
}

isolated function properties(mcpv2:ToolDefinition tool) returns map<json>|error =>
    (tool.inputSchema.toJson()).properties.ensureType();

@test:Config
function testInjectedArgumentsAndInterimResultsStayOutOfSchemas() returns error? {
    mcpv2:ToolDefinition tool = (check schemaTools()).get("deleteFile");
    test:assertEquals((check properties(tool)).keys(), ["path"]);
    test:assertEquals(tool.inputSchema.required, ["path"]);
    test:assertEquals(tool.outputSchema.toJson(), {"type": "string"});
}

@test:Config
function testPropertiesFollowParameterOrder() returns error? {
    mcpv2:ToolDefinition tool = (check schemaTools()).get("locate");
    test:assertEquals((check properties(tool)).keys(), ["street", "city", "country", "zip"]);
}

@test:Config
function testNilableAliasAllowsOmissionAndNull() returns error? {
    mcpv2:ToolDefinition tool = (check schemaTools()).get("viaAlias");
    test:assertEquals(tool.inputSchema.required ?: [], []);
    mcpv2:StreamableHttpClient schemaClient = check new ("http://localhost:8795/schemas");
    _ = check schemaClient->connect({name: "schema-client", version: "1.0.0"});
    foreach mcpv2:CallToolParams callParams in [
        {name: "viaAlias", arguments: {}}, {name: "viaAlias", arguments: {userName: ()}}
    ] {
        mcpv2:CallToolResult result = check schemaClient->callTool(callParams);
        test:assertFalse(result.isError ?: false, result.toString());
        mcpv2:TextContent content = check result.content[0].ensureType();
        test:assertEquals(content.text, "anonymous");
    }
    check schemaClient->close();
}

@test:Config
function testEscapedParameterNames() returns error? {
    mcpv2:ToolDefinition tool = (check schemaTools()).get("quote");
    test:assertEquals((check properties(tool)).keys(), ["a\"b", "c\\d"]);
}

@test:Config
function testEscapedParameterKeepsHeaderAndDescription() returns error? {
    mcpv2:ToolDefinition tool = (check schemaTools()).get("escapedHeader");
    test:assertEquals((check properties(tool))["a\\b"],
            {"type": "string", "x-mcp-header": "Region", "description": "Region code"});
}

@test:Config
function testEscapedParameterNamesBindArguments() returns error? {
    mcpv2:StreamableHttpClient schemaClient = check new ("http://localhost:8795/schemas");
    _ = check schemaClient->connect({name: "schema-client", version: "1.0.0"});
    mcpv2:CallToolResult result = check schemaClient->callTool({name: "quote", arguments: {"a\"b": "x", "c\\d": "y"}});
    test:assertFalse(result.isError ?: false, result.toString());
    mcpv2:TextContent text = check result.content[0].ensureType();
    test:assertEquals(text.text, "xy");
}

@test:Config
function testParameterDocsDescribeArguments() returns error? {
    map<mcpv2:ToolDefinition> tools = check schemaTools();
    test:assertEquals((check properties(tools.get("listItems")))["limit"],
            {"type": "integer", "description": "The maximum number of items"});
    json city = (check properties(tools.get("find")))["city"];
    test:assertEquals(check city.description, "The city, as \"Name, ST\" or {Name: ST}");
    test:assertTrue(city.toJsonString().includes("\"New York, NY\""), city.toJsonString());
    test:assertTrue(city.toJsonString().includes("\"Los Angeles: CA\""), city.toJsonString());
}

@test:Config
function testTypeDocsDescribeSchemas() returns error? {
    json 'order = (check properties((check schemaTools()).get("place")))["order"];
    // The argument's own description replaces the one of its type.
    test:assertEquals(check 'order.description, "The order to place");
    json lines = check 'order.properties.lines;
    test:assertEquals(check lines.description, "The order lines");
    test:assertEquals(check lines.items.description, "An order line.");
    test:assertEquals(check lines.items.properties.code.description, "The item code");
}

@test:Config
function testLiteralHeadersKeepTypesAndConstraints() returns error? {
    mcpv2:ToolDefinition tool = (check schemaTools()).get("literalHeaders");
    map<json> fields = check properties(tool);
    test:assertEquals(check fields.city.'type, "string");
    test:assertEquals(check fields.city.x\-mcp\-header, "City");
    test:assertTrue(fields["city"].toJsonString().includes("New York, NY"));
    test:assertEquals(check fields.level.'type, "integer");
    test:assertEquals(check fields.level.'enum, [1, 2]);
    test:assertEquals(fields["enabled"], {"type": "boolean", "const": true, "x-mcp-header": "Enabled"});
}

@test:Config
function testUnionHeadersHaveATypeAndAreMirrored() returns error? {
    map<json> fields = check properties((check schemaTools()).get("unionHeaders"));
    test:assertEquals(check fields.zone.'type, "string");
    test:assertEquals(check fields.size.'type, "integer");
    test:assertEquals(check callSchemaTool("unionHeaders", {zone: "global", size: 300}), "global");
}

@test:Config
function testEscapedHttpHeadersAreNotArguments() returns error? {
    mcpv2:ToolDefinition tool = (check schemaTools()).get("httpHeaders");
    test:assertEquals((check properties(tool)).keys(), ["q"]);
    map<json> arguments = {q: "a", "trace-id": "spoofed", "x-span": "spoofed", zones: {"zone-id": "spoofed"}};
    test:assertEquals(check callSchemaTool("httpHeaders", arguments), "none,none,none,none");
    map<string> headers = {"X-Trace": "t", "X-Span": "s", "X-Zone": "z", "X-Area": "a"};
    test:assertEquals(check callSchemaTool("httpHeaders", arguments, headers), "t,s,z,a");
}

@test:Config
function testEverySpellingOfAnEscapedNameIsMatched() returns error? {
    mcpv2:ToolDefinition tool = (check schemaTools()).get("spelledNames");
    test:assertEquals(check properties(tool), {
        "zip-code": {"type": "string", "description": "Postal code"},
        "from": {"type": "string", "description": "Sender"}
    });
    map<json> arguments = {"zip-code": "1", "from": "a", "trace-id": "spoofed", "x_span": "spoofed",
        cells: {"cell-id": "spoofed"}};
    test:assertEquals(check callSchemaTool("spelledNames", arguments), "none,none,none");
    map<string> headers = {"X-Trace": "t", "x_span": "s", "X-Cell": "c"};
    test:assertEquals(check callSchemaTool("spelledNames", arguments, headers), "t,s,c");
}

@test:Config
function testLargeTypesStayListable() returns error? {
    mcpv2:ToolDefinition tool = (check schemaTools()).get("wide");
    map<json> fields = check properties(tool);
    test:assertEquals(fields["value"], {"$ref": "#/$defs/Wide6"});
    test:assertEquals(check fields.city.'type, "string");
    test:assertEquals(check fields.city.x\-mcp\-header, "City");
}

isolated function callSchemaTool(string name, map<json> arguments, map<string> headers = {}) returns string|error {
    mcpv2:StreamableHttpClient schemaClient = check new ("http://localhost:8795/schemas");
    _ = check schemaClient->connect({name: "schema-client", version: "1.0.0"});
    // The client mirrors arguments into headers for the tools it has listed.
    _ = check schemaClient->listTools();
    mcpv2:CallToolResult result = check schemaClient->callTool({name, arguments}, headers);
    check schemaClient->close();
    mcpv2:TextContent content = check result.content[0].ensureType();
    return content.text;
}

@test:Config
function testRecursiveTypesHaveSchemas() returns error? {
    mcpv2:ToolDefinition tool = (check schemaTools()).get("count");
    test:assertTrue(tool.inputSchema.toJsonString().includes("$ref"), tool.inputSchema.toJsonString());
    test:assertTrue(tool.outputSchema.toJsonString().includes("$ref"), tool.outputSchema.toJsonString());
}

@test:Config
function testUndescribableResultsStayUnstructured() returns error? {
    map<mcpv2:ToolDefinition> tools = check schemaTools();
    foreach string name in ["retAny", "retObject", "retHttpResponse", "retStream", "retXml"] {
        test:assertTrue(tools.get(name).outputSchema is (), name);
    }
}
