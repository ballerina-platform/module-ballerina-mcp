import ballerina/mcp.v2 as mcp;

# E_BOX
public type Box record {|
    # E_BOX_FIELD
    int w;
    Inner inner?;
|};

# E_INNER
public type Inner record {|
    # E_INNER_FIELD
    int i;
|};

# E_SUB_TYPE
public type SubArg record {|
    # E_SUB_FIELD
    string s;
|};

# N_SHAPES_UNUSED
public type Unrelated record {|
    # N_SHAPES_UNUSED_FIELD
    int y;
|};

listener mcp:StreamableHttpListener sl = check new (9312, host = "127.0.0.1");

service mcp:StreamableHttpService /mcp on sl {
    remote function subTool(SubArg a) returns string => a.s;
}
