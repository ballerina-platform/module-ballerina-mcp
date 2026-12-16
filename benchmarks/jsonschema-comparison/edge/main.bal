import ballerina/mcp.v2 as mcp;
import edge.shapes;

listener mcp:StreamableHttpListener l = check new (9311, host = "127.0.0.1");

# E_BASE_TYPE
type Base record {
    # E_BASE_FIELD
    string id;
};

# E_INCL_TYPE
type WithInclusion record {|
    *Base;
    # E_INCL_FIELD
    int n;
|};

# E_ROW_TYPE
type Row record {|
    # E_ROW_KEY
    readonly string key;
    # E_ROW_VAL
    int val;
|};

# E_ALIAS_TARGET
type AliasTarget record {|
    # E_ALIAS_TARGET_FIELD
    string a;
|};

# E_ALIAS
type Alias AliasTarget;

# E_NODE_TYPE
type Node record {|
    # E_NODE_VALUE
    int value;
    Node? next = ();
|};

# E_ESC_TYPE
type 'Order record {|
    # E_ESC_FIELD
    string 'type;
|};

# E_RO_TYPE
type Ro record {|
    # E_RO_FIELD
    int x;
|};

# E_MAPVAL
type MapVal record {|
    # E_MAPVAL_FIELD
    int m;
|};

# E_TUPLE_REST
type TupleRest record {|
    # E_TUPLE_REST_FIELD
    int t;
|};

# E_OUT_TYPE
type Out record {|
    # E_OUT_FIELD
    string o;
|};

# E_QUOTES "quoted" `ticked` \ backslash
type Quoted record {|
    # E_QUOTES_FIELD "q" ${x} \n
    int q;
|};

# E_DEFAULT_TYPE
type WithDefault record {|
    # E_DEFAULT_FIELD
    int d = 3;
|};

# E_DYN_TYPE
type DynArg record {|
    # E_DYN_FIELD
    int z;
|};

# E_ENUM
enum Level {
    # E_ENUM_MEMBER
    LOW,
    HIGH
}

# E_UNIONA
type UA record {|
    # E_UNIONA_FIELD
    "a" kind;
|};

# E_UNIONB
type UB record {|
    # E_UNIONB_FIELD
    "b" kind;
|};

# N_UNUSED
type Unused record {|
    # N_UNUSED_FIELD
    int u;
|};

# N_PRIVATE_HELPER_ARG
type HelperArg record {|
    # N_PRIVATE_HELPER_FIELD
    int h;
|};

service mcp:StreamableHttpService /mcp on l {
    remote function inclusion(WithInclusion w) returns string => w.id;
    remote function rows(table<Row> key(key) t) returns int => t.length();
    remote function alias(Alias a) returns string => a.a;
    remote function linked(Node n) returns int => n.value;
    remote function escaped('Order o) returns string => o.'type;
    remote function readonlyArg(readonly & Ro r) returns int => r.x;
    remote function mapArg(map<MapVal> m) returns int => m.length();
    remote function tupleArg([int, TupleRest...] t) returns int => t[0];
    remote function output() returns Out|error => {o: "x"};
    remote function quoted(Quoted q) returns int => q.q;
    remote function defaulted(WithDefault w = {}) returns int => w.d;
    remote function level(Level lv) returns string => lv;
    remote function unionArg(UA|UB u) returns string => u.kind;
    remote function crossModule(shapes:Box b) returns int => b.w;
    remote function inlineArg(record {|
                # E_INLINE_FIELD
                int p;
            |} r) returns int => r.p;
    remote function inlineOut() returns record {|
                # E_INLINE_OUT_FIELD
                int q;
            |} => {q: 1};
}

function helper(HelperArg a, record {|
            # N_HELPER_INLINE
            int b;
        |} r) returns int => a.h + r.b;

mcp:StreamableHttpService dyn = service object {
    @mcp:Tool {description: "dyn"}
    remote function dynTool(DynArg a) returns int => a.z + helper({h: 1}, {b: 2});
};

function init() returns error? {
    check l.attach(dyn, "/dyn");
}
