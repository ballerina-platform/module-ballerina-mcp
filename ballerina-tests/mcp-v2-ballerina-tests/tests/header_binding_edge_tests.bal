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

import ballerina/http;
import ballerina/mcp.v2 as mcpv2;
import ballerina/test;

// A nilable field binds to nil when the header is absent; an optional field is left out entirely.
type NilableFieldHeaders record {|
    string authorization;
    @http:Header {name: "X-Tenant-Id"}
    string? tenantId;
|};

type RequiredFieldHeaders record {|
    @http:Header {name: "X-Required"}
    string required;
|};

type ReadonlyHeaders readonly & record {|
    string authorization;
    int retries;
|};

type TestEscapedHeaders record {|
    @http:Header {name: "X-Trace-Id"}
    string 'trace\-id;
    string 'x\-region;
    @http:Header {name: "X-Zone"}
    string 'cloud\.zone;
    @http:Header {name: "X-Cell"}
    string 'cloud\u{2D}cell;
|};

@mcpv2:StreamableHttpServiceConfig {
    info: {name: "header-binding-edge-test-server", version: "1.0.0"},
    sessionMode: mcpv2:STATELESS
}
isolated service mcpv2:StreamableHttpService /mcp on new mcpv2:StreamableHttpListener(8783) {

    @mcpv2:Tool {description: "Binds fractional header types"}
    isolated remote function readFractions(@http:Header {name: "X-Ratio"} float ratio,
            @http:Header {name: "X-Amount"} decimal amount) returns string {
        return ratio.toString() + ":" + amount.toString();
    }

    @mcpv2:Tool {description: "Binds a record whose field is nilable rather than optional"}
    isolated remote function readNilableField(@http:Header NilableFieldHeaders hdrs) returns string {
        return hdrs.authorization + ":" + (hdrs.tenantId ?: "<nil>");
    }

    @mcpv2:Tool {description: "Binds a nilable record of headers"}
    isolated remote function readNilableRecord(@http:Header RequiredFieldHeaders? hdrs) returns string {
        return hdrs is () ? "<no-record>" : hdrs.required;
    }

    @mcpv2:Tool {description: "Binds a record whose required header may be missing"}
    isolated remote function readRequiredRecord(@http:Header RequiredFieldHeaders hdrs) returns string {
        return hdrs.required;
    }

    @mcpv2:Tool {description: "Binds a readonly record of headers"}
    isolated remote function readReadonlyRecord(@http:Header ReadonlyHeaders hdrs) returns string {
        return hdrs.authorization + ":" + hdrs.retries.toString();
    }

    @mcpv2:Tool {description: "Binds a nilable readonly header array"}
    isolated remote function readNilableTags(@http:Header {name: "X-Tag"} (readonly & string[])? tags)
            returns string {
        return tags is () ? "<none>" : string:'join(",", ...tags);
    }

    @mcpv2:Tool {description: "Binds a named header to an escaped parameter"}
    isolated remote function readEscaped(@http:Header {name: "x-trace"} string? 'x\-trace, string q)
            returns string {
        return q + ":" + ('x\-trace ?: "<none>");
    }

    @mcpv2:Tool {description: "Binds a header by the name of an escaped parameter"}
    isolated remote function readEscapedDefault(@http:Header string? 'x\-trace) returns string {
        return 'x\-trace ?: "<none>";
    }

    @mcpv2:Tool {description: "Binds a header to a parameter whose name is encoded at run time"}
    isolated remote function readEncoded(@http:Header string? 'x\.trace) returns string {
        return 'x\.trace ?: "<none>";
    }

    @mcpv2:Tool {description: "Binds a header to a parameter spelled with a unicode escape"}
    isolated remote function readUnicode(@http:Header string? 'x\u{2D}trace) returns string {
        return 'x\u{2D}trace ?: "<none>";
    }

    @mcpv2:Tool {description: "Binds a header to a parameter with a redundant escape"}
    isolated remote function readRedundant(@http:Header string? 'x\_trace) returns string {
        return 'x\_trace ?: "<none>";
    }

    @mcpv2:Tool {description: "Binds a header to a quoted parameter"}
    isolated remote function readQuoted(@http:Header string? 'from) returns string {
        return 'from ?: "<none>";
    }

    @mcpv2:Tool {description: "Binds a record with escaped header fields"}
    isolated remote function readEscapedRecord(@http:Header TestEscapedHeaders hdrs) returns string {
        return string:'join(":", hdrs.'trace\-id, hdrs.'x\-region, hdrs.'cloud\.zone, hdrs.'cloud\u{2D}cell);
    }

    @mcpv2:Tool {description: "Receives the request metadata of the tool call"}
    isolated remote function readMeta(mcpv2:RequestMeta? meta) returns string {
        return meta is () ? "<no-meta>" : (meta.progressToken ?: "<no-token>").toString();
    }
}

final mcpv2:StreamableHttpClient edgeHeaderClient = check new ("http://localhost:8783/mcp");
final http:Client rawEdgeHeaderClient = check new ("http://localhost:8783");

@test:Config
function testEdgeHeaderBindingClientInit() returns error? {
    _ = check edgeHeaderClient->connect({name: "edge-header-test-client", version: "1.0.0"});
}

@test:Config {dependsOn: [testEdgeHeaderBindingClientInit]}
function testFractionalHeaderTypesAreConverted() returns error? {
    mcpv2:CallToolResult result = check edgeHeaderClient->callTool({name: "readFractions"},
        {"X-Ratio": "0.25", "X-Amount": "10.50"});
    test:assertEquals(check getTextResult(result), "0.25:10.50");
}

@test:Config {dependsOn: [testEdgeHeaderBindingClientInit]}
function testFractionalHeaderConversionFailure() returns error? {
    json payload = check rawCallTool(rawEdgeHeaderClient, "readFractions",
        {"X-Ratio": "not-a-number", "X-Amount": "1.0"});
    string message = check getRawErrorMessage(payload);
    test:assertTrue(message.includes("header binding failed for parameter 'X-Ratio'"),
        msg = "unexpected error: " + message);
}

@test:Config {dependsOn: [testEdgeHeaderBindingClientInit]}
function testNilableRecordFieldBindsToNilWhenAbsent() returns error? {
    mcpv2:CallToolResult present = check edgeHeaderClient->callTool({name: "readNilableField"},
        {"authorization": "Bearer token", "X-Tenant-Id": "acme"});
    test:assertEquals(check getTextResult(present), "Bearer token:acme");

    mcpv2:CallToolResult absent = check edgeHeaderClient->callTool({name: "readNilableField"},
        {"authorization": "Bearer token"});
    test:assertEquals(check getTextResult(absent), "Bearer token:<nil>");
}

@test:Config {dependsOn: [testEdgeHeaderBindingClientInit]}
function testNilableRecordBindsToNilWhenRequiredHeaderIsMissing() returns error? {
    mcpv2:CallToolResult absent = check edgeHeaderClient->callTool({name: "readNilableRecord"});
    test:assertEquals(check getTextResult(absent), "<no-record>");

    mcpv2:CallToolResult present = check edgeHeaderClient->callTool({name: "readNilableRecord"},
        {"X-Required": "value"});
    test:assertEquals(check getTextResult(present), "value");
}

@test:Config {dependsOn: [testEdgeHeaderBindingClientInit]}
function testRequiredRecordHeaderIsReported() returns error? {
    json payload = check rawCallTool(rawEdgeHeaderClient, "readRequiredRecord", {});
    string message = check getRawErrorMessage(payload);
    test:assertTrue(message.includes("no header value found for 'X-Required'"),
        msg = "unexpected error: " + message);
}

@test:Config {dependsOn: [testEdgeHeaderBindingClientInit]}
function testReadonlyRecordOfHeaders() returns error? {
    mcpv2:CallToolResult result = check edgeHeaderClient->callTool({name: "readReadonlyRecord"},
        {"authorization": "Bearer token", "retries": "3"});
    test:assertEquals(check getTextResult(result), "Bearer token:3");
}

@test:Config {dependsOn: [testEdgeHeaderBindingClientInit]}
function testNilableReadonlyHeaderArray() returns error? {
    mcpv2:CallToolResult absent = check edgeHeaderClient->callTool({name: "readNilableTags"});
    test:assertEquals(check getTextResult(absent), "<none>");

    json payload = check rawCallTool(rawEdgeHeaderClient, "readNilableTags", {"X-Tag": ["a", "b"]});
    test:assertEquals(check getRawTextResult(payload), "a,b");
}

@test:Config {dependsOn: [testEdgeHeaderBindingClientInit]}
function testRequestMetadataParameterBinding() returns error? {
    mcpv2:CallToolResult withToken = check edgeHeaderClient->callTool({
        name: "readMeta",
        _meta: {progressToken: "token-1"}
    });
    test:assertEquals(check getTextResult(withToken), "token-1");

    mcpv2:CallToolResult withoutMeta = check edgeHeaderClient->callTool({name: "readMeta"});
    test:assertEquals(check getTextResult(withoutMeta), "<no-meta>");
}

@test:Config {dependsOn: [testEdgeHeaderBindingClientInit]}
function testEscapedHeaderParamIgnoresArgument() returns error? {
    mcpv2:CallToolResult spoofed = check edgeHeaderClient->callTool(
        {name: "readEscaped", arguments: {"q": "a", "x-trace": "spoof"}});
    test:assertEquals(check getTextResult(spoofed), "a:<none>");

    mcpv2:CallToolResult both = check edgeHeaderClient->callTool(
        {name: "readEscaped", arguments: {"q": "a", "x-trace": "spoof"}}, {"x-trace": "real"});
    test:assertEquals(check getTextResult(both), "a:real");
}

function escapedParamTools() returns map<[string, string]> => {
    "dash": ["readEscapedDefault", "x-trace"],
    "dot": ["readEncoded", "x.trace"],
    "unicode": ["readUnicode", "x-trace"],
    "redundant escape": ["readRedundant", "x_trace"],
    "quoted": ["readQuoted", "from"]
};

@test:Config {dependsOn: [testEdgeHeaderBindingClientInit], dataProvider: escapedParamTools}
function testEscapedHeaderParamDefaultName(string toolName, string headerName) returns error? {
    // "x&0046trace" is the encoded form of 'x\.trace, which the runtime exposes as the parameter name.
    map<anydata> arguments = {[headerName]: "spoof", "x&0046trace": "spoof"};
    mcpv2:CallToolResult spoofed = check edgeHeaderClient->callTool({name: toolName, arguments});
    test:assertEquals(check getTextResult(spoofed), "<none>");

    mcpv2:CallToolResult both = check edgeHeaderClient->callTool({name: toolName, arguments}, {[headerName]: "real"});
    test:assertEquals(check getTextResult(both), "real");
}

@test:Config {dependsOn: [testEdgeHeaderBindingClientInit]}
function testEscapedHeaderRecordFields() returns error? {
    mcpv2:CallToolResult result = check edgeHeaderClient->callTool(
        {name: "readEscapedRecord", arguments: {}},
        {"X-Trace-Id": "trace-1", "x-region": "eu", "X-Zone": "z1", "X-Cell": "c1"});
    test:assertEquals(check getTextResult(result), "trace-1:eu:z1:c1");
}
