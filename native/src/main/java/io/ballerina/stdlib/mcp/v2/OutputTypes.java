/*
 * Copyright (c) 2026, WSO2 LLC. (http://www.wso2.com).
 *
 * WSO2 LLC. licenses this file to you under the Apache License,
 * Version 2.0 (the "License"); you may not use this file except
 * in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied. See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */

package io.ballerina.stdlib.mcp.v2;

import io.ballerina.runtime.api.creators.TypeCreator;
import io.ballerina.runtime.api.types.Type;
import io.ballerina.runtime.api.types.TypeTags;
import io.ballerina.runtime.api.types.UnionType;
import io.ballerina.runtime.api.utils.TypeUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * Derives the type of a tool's successful results from its return type.
 */
final class OutputTypes {
    private static final String MCP_PACKAGE_NAME = "mcp.v2";
    private static final String INPUT_REQUIRED_RESULT_TYPE_NAME = "InputRequiredResult";

    private OutputTypes() {
    }

    /**
     * Returns the return type without its error and {@code InputRequiredResult} members.
     *
     * @param returnType the tool's return type
     * @return the type of its successful results, or null when it has none
     */
    static Type successType(Type returnType) {
        if (!hasUnsuccessful(returnType)) {
            return returnType;
        }
        List<Type> members = new ArrayList<>();
        collectSuccessful(returnType, members);
        if (members.isEmpty()) {
            return null;
        }
        return members.size() == 1 ? members.get(0) : TypeCreator.createUnionType(members);
    }

    // Named members without unsuccessful parts are kept whole, so their names and docs reach the schema.
    private static void collectSuccessful(Type type, List<Type> members) {
        if (isUnsuccessful(type)) {
            return;
        }
        if (hasUnsuccessful(type) && TypeUtils.getImpliedType(type) instanceof UnionType union) {
            union.getMemberTypes().forEach(member -> collectSuccessful(member, members));
            return;
        }
        members.add(type);
    }

    private static boolean hasUnsuccessful(Type type) {
        if (isUnsuccessful(type)) {
            return true;
        }
        return TypeUtils.getImpliedType(type) instanceof UnionType union
                && union.getMemberTypes().stream().anyMatch(OutputTypes::hasUnsuccessful);
    }

    private static boolean isUnsuccessful(Type type) {
        Type implied = TypeUtils.getImpliedType(type);
        if (implied.getTag() == TypeTags.ERROR_TAG) {
            return true;
        }
        return implied.getPackage() != null
                && MCP_PACKAGE_NAME.equals(implied.getPackage().getName())
                && INPUT_REQUIRED_RESULT_TYPE_NAME.equals(implied.getName());
    }
}
