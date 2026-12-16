import ballerina/constraint;
import ballerina/mcp.v2 as mcp;
import schema_corpus.models;

configurable int port = ?;
listener mcp:StreamableHttpListener corpusListener = check new (port, host = "127.0.0.1");

# Shape colour.
enum Color {
    RED,
    GREEN,
    BLUE
}

# A circle.
type Circle record {|
    "circle" kind;
    # Radius in cm
    float radius;
|};

# A square.
type Square record {|
    "square" kind;
    # Side length in cm
    float side;
|};

type Shape Circle|Square;

# A failed lookup.
type LookupError distinct error;

type ShapeResult Shape|error;

type AddressLookup models:Address|LookupError?;

# A node of a binary tree.
type TreeNode record {|
    int value;
    TreeNode? left = ();
    TreeNode? right = ();
|};

# An open record that accepts extra fields.
type OpenSettings record {
    string mode;
};

type StringBag record {|
    string id;
    string...;
|};

type FieldKinds record {|
    string required;
    string optional?;
    string? nilable;
    string? nilableOptional?;
    int defaulted = 5;
    readonly string frozen;
|};

type Row record {|
    readonly int id;
    string label;
|};

type Constrained record {|
    @constraint:String {minLength: 3, maxLength: 10, pattern: re `[a-z]+`}
    string code;
    @constraint:Int {minValue: 1, maxValue: 100}
    int quantity;
    @constraint:Array {maxLength: 2}
    string[] tags;
|};

type Keyword record {|
    string 'type;
    int 'from;
|};

type Wrapped readonly & record {|
    string label;
|};

type Order record {|
    models:Customer customer;
    models:Address shipTo;
    models:Address billTo?;
|};

service mcp:StreamableHttpService /mcp on corpusListener {

    # Primitives.
    #
    # + i - An integer
    # + f - A float
    # + d - A decimal
    # + s - A string
    # + b - A boolean
    remote isolated function primitives(int i, float f, decimal d, string s, boolean b) returns json
        => {i, f, d, s, b};

    # Integer subtypes.
    remote isolated function intSubtypes(byte octet, int:Signed8 small, int:Unsigned16 port, string:Char letter)
        returns json => {octet, small, port, letter};

    # Nilable and defaultable arguments.
    #
    # + query - Search query, may be null
    # + 'limit - Maximum number of results
    remote isolated function optionality(string? query, int 'limit = 10) returns json => {query, 'limit};

    # Arrays.
    remote isolated function arrays(string[] names, int[3] triple, int[][] matrix, json[] blobs) returns json
        => {names, triple, matrix, blobs};

    # Tuples.
    remote isolated function tuples([string, int] pair, [int, string...] head) returns json => {pair, head};

    # Maps.
    remote isolated function maps(map<string> labels, map<json> extra, map<models:Address> sites) returns json
        => {labels: labels.toJson(), extra, sites: sites.toJson()};

    # Records with every kind of field.
    remote isolated function recordFields(FieldKinds fields) returns json => fields.toJson();

    # Open and rest-typed records.
    remote isolated function openRecords(OpenSettings settings, StringBag bag) returns json
        => {settings: settings.toJson(), bag: bag.toJson()};

    # An enum.
    #
    # + color - Colour of the shape
    remote isolated function literalEnum(Color color) returns json => color;

    # A union of string literals.
    #
    # + direction - Sort direction
    remote isolated function literalStrings("asc"|"desc" direction) returns json => direction;

    // BEGIN openapi-unsupported
    # A string singleton.
    #
    # + version - Fixed version
    remote isolated function literalSingleton("v1" version) returns json => version;
    // END openapi-unsupported

    # A union of int literals.
    #
    # + level - Severity level
    remote isolated function literalInts(1|2|3 level) returns json => level;

    # A union of float literals.
    #
    # + ratio - Allowed ratio
    remote isolated function literalFloats(0.5|1.5 ratio) returns json => ratio;

    # Unions.
    #
    # + shape - A circle or a square
    # + idOrName - Lookup key
    # + amount - Any number
    remote isolated function unions(Shape shape, int|string idOrName, float|decimal amount) returns json
        => {shape: shape.toJson(), idOrName, amount};

    // BEGIN openapi-unsupported
    # Recursive types.
    remote isolated function recursive(TreeNode tree) returns json => tree.toJson();
    // END openapi-unsupported

    # Open-ended data.
    remote isolated function openData(json payload, anydata anything, map<anydata> bag) returns json
        => {payload, anything: anything.toJson(), bag: bag.toJson()};

    # Tables.
    remote isolated function tables(table<Row> key(id) rows) returns json => rows.toJson();

    # Constraint annotations.
    remote isolated function constraints(Constrained input) returns json => input.toJson();

    # Escaped identifiers.
    #
    # + keyword - A record with keyword field names
    remote isolated function keywords(Keyword keyword) returns json => keyword.toJson();

    # Types from another module, with doc comments.
    #
    # + 'order - The order
    remote isolated function crossModule(Order 'order) returns json => 'order.toJson();

    # Nilable records and readonly intersections.
    remote isolated function nilableRecord(models:Address? address, Wrapped wrapped) returns json
        => {address: address.toJson(), wrapped: wrapped.toJson()};

    # Uses an explicit argument description.
    # + city - Ignored doc comment
    # + days - Number of days
    remote isolated function explicitDescription(@mcp:Argument {description: "Explicit city"} string city,
            int days = 1) returns json => {city, days};

    # Takes an inline record.
    # + point - A point
    remote isolated function inlineRecord(record {|
                # ZZINLINE_TOOL_DOC
                int x;
            |} point) returns json => point.x;

    # Mirrors an argument into a header.
    # + region - The region code
    # + query - The search text
    remote isolated function headerArgs(@mcp:Argument {headerName: "Region"} string region, string query)
        returns json => {region, query};

    // Output schemas.

    # Returns a record.
    remote isolated function outRecord() returns models:Customer|error
        => {name: "a", address: {street: "s", city: "c"}};

    # Returns a string.
    remote isolated function outString() returns string => "x";

    # Returns an array.
    remote isolated function outArray() returns int[] => [1, 2];

    # Returns a union.
    remote isolated function outUnion() returns Shape|error => <Circle>{kind: "circle", radius: 1};

    # Returns a nilable record.
    remote isolated function outNilable() returns models:Address? => ();

    # Returns json.
    remote isolated function outJson() returns json => {};

    # Returns a recursive type.
    remote isolated function outRecursive() returns TreeNode => {value: 1};

    # Returns an enum.
    remote isolated function outEnum() returns Color => RED;

    # Returns a union through an alias that includes error.
    remote isolated function outAlias() returns ShapeResult => <Square>{kind: "square", side: 2};

    # Returns nil through an alias with a custom error.
    remote isolated function outNilableAlias() returns AddressLookup => ();

    # Returns a record or asks for input.
    remote isolated function outInputRequired() returns models:Customer|mcp:InputRequiredResult|error
        => <models:Customer>{name: "a", address: {street: "s", city: "c"}};
}
