/*******************************************************************************
 * Copyright (c) 2026
 * Karlsruhe Institute of Technology (KIT)
 *
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v2.0
 * which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 *
 * Contributors:
 *     Manar Mazkatli - initial API and implementation
 ******************************************************************************/
package cipm.consistency.cpr.measurementshelper.validation;

import java.util.Iterator;

import org.eclipse.emf.ecore.EObject;
import org.palladiosimulator.pcm.core.PCMRandomVariable;
import org.palladiosimulator.pcm.repository.Repository;
import org.palladiosimulator.pcm.seff.InternalAction;
import org.palladiosimulator.pcm.seff.seff_performance.ParametricResourceDemand;

/**
 * Reads and writes the resource demand specification of an {@link InternalAction}.
 *
 * <p>Mirrors the convention of the {@code measurementsPcmUpdate} Reactions: the calibrated resource
 * demand is the specification of the first {@link ParametricResourceDemand} of the action.</p>
 *
 * @author Manar Mazkatli
 */
public final class ResourceDemandAccess {

    private ResourceDemandAccess() {
        // Utility class
    }

    /**
     * @param action the internal action
     * @return the current resource demand specification, or {@code null} if the action has no
     *         (specified) resource demand
     */
    public static String getSpecification(InternalAction action) {
        PCMRandomVariable variable = getVariable(action);
        return variable == null ? null : variable.getSpecification();
    }

    /**
     * Sets the resource demand specification.
     *
     * @param action the internal action
     * @param specification the new specification
     * @return {@code true} if the specification was set, {@code false} if the action has no (specified)
     *         resource demand
     */
    public static boolean setSpecification(InternalAction action, String specification) {
        PCMRandomVariable variable = getVariable(action);
        if (variable == null) {
            return false;
        }
        variable.setSpecification(specification);
        return true;
    }

    /**
     * Finds an internal action by its ID within a repository.
     *
     * @param repository the repository to search
     * @param internalActionId the ID of the internal action
     * @return the internal action or {@code null}
     */
    public static InternalAction findInternalAction(Repository repository, String internalActionId) {
        if (repository == null || internalActionId == null) {
            return null;
        }
        for (Iterator<EObject> it = repository.eAllContents(); it.hasNext();) {
            EObject obj = it.next();
            if (obj instanceof InternalAction && internalActionId.equals(((InternalAction) obj).getId())) {
                return (InternalAction) obj;
            }
        }
        return null;
    }

    private static PCMRandomVariable getVariable(InternalAction action) {
        if (action == null || action.getResourceDemand_Action().isEmpty()) {
            return null;
        }
        ParametricResourceDemand demand = action.getResourceDemand_Action().get(0);
        return demand.getSpecification_ParametericResourceDemand();
    }
}
