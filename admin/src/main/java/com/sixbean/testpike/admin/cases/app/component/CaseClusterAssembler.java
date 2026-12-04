package com.sixbean.testpike.admin.cases.app.component;

import com.sixbean.testpike.admin.cases.api.dto.CaseClusterMember;
import com.sixbean.testpike.admin.cases.api.dto.CaseClusterView;
import com.sixbean.testpike.admin.cases.api.dto.CaseView;
import com.sixbean.testpike.common.util.TitleIdempotentMerge;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;


/**
 * Groups review-queue cases that carry near-duplicate titles.
 *
 * <p>The grouping rule and the similarity cut are the ones already shared with
 * generation-time de-duplication ({@link TitleIdempotentMerge}), so a cluster
 * shown here is exactly what the generation guard would have refused. Case rows
 * carry no rule text of their own, hence the empty criteria operand.
 */
@Component
public class CaseClusterAssembler {

    /** Rows that match nobody stay out of the report: a unique case is not a duplicate to review. */
    private static final int MIN_CLUSTER_SIZE = 2;

    public List<CaseClusterView> assemble(List<CaseView> cases, double threshold, int clusterLimit) {
        if (cases == null || cases.isEmpty() || clusterLimit <= 0) {
            return List.of();
        }
        List<CaseClusterMember> members = new ArrayList<>(cases.size());
        for (CaseView view : cases) {
            if (view == null) {
                continue;
            }
            members.add(new CaseClusterMember(view.id(), view.caseNo(), view.title(), view.status()));
        }
        List<List<CaseClusterMember>> grouped = TitleIdempotentMerge.clusterNearDuplicates(
                members, CaseClusterMember::title, (CaseClusterMember member) -> "", threshold);

        List<CaseClusterView> clusters = new ArrayList<>();
        for (List<CaseClusterMember> group : grouped) {
            if (group.size() < MIN_CLUSTER_SIZE) {
                continue;
            }
            clusters.add(new CaseClusterView(group.get(0), List.copyOf(group), group.size()));
        }
        clusters.sort(Comparator.comparingInt(CaseClusterView::size).reversed()
                .thenComparing(cluster -> cluster.representative().caseNo() == null
                        ? "" : cluster.representative().caseNo()));
        if (clusters.size() <= clusterLimit) {
            return clusters;
        }
        return List.copyOf(clusters.subList(0, clusterLimit));
    }
}
