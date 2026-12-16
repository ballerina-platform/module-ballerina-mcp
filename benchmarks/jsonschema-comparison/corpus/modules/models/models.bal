# A postal address.
#
# + city - City name
public type Address record {|
    # Street and number
    string street;
    string city;
    # ISO country code
    string country = "LK";
|};

# A customer of the store.
public type Customer record {|
    # Full name
    string name;
    # Postal address
    Address address;
    # Optional contact numbers
    string[] phones?;
|};

# ZZUNUSED_MODELS_DOC
public type Unrelated record {|
    # ZZUNUSED_MODELS_FIELD_DOC
    int y;
|};
