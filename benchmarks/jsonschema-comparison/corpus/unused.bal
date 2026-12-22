// Documented types and records that no tool reaches, to check which ones the compiler plugin annotates.

# ZZUNUSED_TYPE_DOC
type Unused record {|
    # ZZUNUSED_FIELD_DOC
    string x;
|};

function helper(record {|
            # ZZINLINE_NONTOOL_DOC
            int a;
        |} r) returns int => r.a;
