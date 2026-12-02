package org.jahia.modules.contentintegrity.graphql;

import graphql.annotations.annotationTypes.GraphQLDescription;
import graphql.annotations.annotationTypes.GraphQLField;
import graphql.annotations.annotationTypes.GraphQLName;
import graphql.annotations.annotationTypes.GraphQLNonNull;
import graphql.annotations.annotationTypes.GraphQLTypeExtension;
import org.jahia.modules.contentintegrity.graphql.model.GqlFixAllExecution;
import org.jahia.modules.contentintegrity.graphql.model.GqlFixAllProgress;
import org.jahia.modules.contentintegrity.graphql.model.GqlIntegrityScan;
import org.jahia.modules.contentintegrity.graphql.model.GqlIntegrityScanProgress;
import org.jahia.modules.graphql.provider.dxm.DXGraphQLProvider;
import org.reactivestreams.Publisher;

@GraphQLTypeExtension(DXGraphQLProvider.Subscription.class)
public class SubscriptionExtensions {

    @GraphQLField
    @GraphQLName("contentIntegrityScan")
    @GraphQLDescription("Follows a scan: its status and its new log lines, until it is over. Requires the permission adminContentIntegrity")
    public static Publisher<GqlIntegrityScanProgress> getScan(@GraphQLName("id") @GraphQLNonNull String executionID) {
        // The same check as the queries: on the WebSocket transport, the provider sets the user of the connection
        QueryExtensions.getService();
        return GqlIntegrityScan.follow(executionID);
    }

    @GraphQLField
    @GraphQLName("contentIntegrityFixAll")
    @GraphQLDescription("Follows a fix of all the errors started by startFixAllErrors: the number of errors processed, until it is over, " +
            "then its outcome. Requires the permission adminContentIntegrity")
    public static Publisher<GqlFixAllProgress> getFixAll(@GraphQLName("id") @GraphQLNonNull String executionID) {
        QueryExtensions.getService();
        return GqlFixAllExecution.follow(executionID);
    }
}
