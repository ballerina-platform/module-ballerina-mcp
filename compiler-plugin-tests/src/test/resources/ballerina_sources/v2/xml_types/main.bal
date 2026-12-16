// Copyright (c) 2026 WSO2 LLC (http://www.wso2.com).
// Licensed under the Apache License, Version 2.0.

import ballerina/mcp.v2 as mcp;

type Page record {|
    string title;
    xml body;
|};

service mcp:StreamableHttpService /mcp on new mcp:StreamableHttpListener(9347) {
    remote isolated function render(Page page) returns string => page.title;

    @mcp:Tool {schema: {"type": "object", "properties": {"page": {"type": "object"}}}}
    remote isolated function renderWithSchema(Page page) returns string => page.title;

    remote isolated function body() returns xml => xml `<p/>`;

    @mcp:Tool {structuredOutput: true}
    remote isolated function requiredBody() returns xml => xml `<p/>`;
}
