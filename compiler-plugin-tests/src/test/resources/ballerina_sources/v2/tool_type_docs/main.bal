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
    # + zone - The zone header
    # + return - The order
    remote isolated function place(Order 'order, @mcp:Argument {description: "Kept"} string note,
            @mcp:Argument {
                headerName: "Region" // Routes the request. }
            } string region, @'mcp:Argument {headerName: "Zone"} string zone) returns Order => 'order;

    remote function lookup(record {|
        # Public identifier
        string itemId;
    |} item) returns string {
        record {|
            # Internal detail
            string itemId;
        |} localItem = item;
        return localItem.itemId;
    }
}

class Helper {
    function lookup(record {|
        # Private identifier
        string itemId;
    |} item) returns string => item.itemId;
}

mcp:StreamableHttpService toolService = service object {
    # Looks up an item.
    #
    # + item - The item to look up
    # + 'limit - The most items to return
    # + return - The identifier
    @mcp:Tool {description: "Dynamic lookup"}
    remote function lookup(record {|
        # Dynamic identifier
        string itemId;
    |} item, int 'limit) returns string => item.itemId;
};
