// Copyright (c) 2026 WSO2 LLC (http://www.wso2.com).
// Licensed under the Apache License, Version 2.0.

import ballerina/mcp.v2 as mcp;

# An order.
type Order record {|
    # The order lines
    Line[] lines;
|};

# An order line.
type Line record {|
    # The item code
    string code;
|};

# A type no tool uses.
type Unused record {|
    # A field no tool uses
    int x;
|};

service mcp:StreamableHttpService /mcp on new mcp:StreamableHttpListener(9348) {
    # Places an order.
    #
    # + 'order - The order to place
    # + note - A note, described by the annotation
    # + region - The region header
    # + return - The order
    remote isolated function place(Order 'order, @mcp:Argument {description: "Kept"} string note,
            @mcp:Argument {headerName: "Region"} string region) returns Order => 'order;
}
