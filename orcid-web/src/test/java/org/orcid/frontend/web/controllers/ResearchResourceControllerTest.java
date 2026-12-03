package org.orcid.frontend.web.controllers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import jakarta.annotation.Resource;
import jakarta.persistence.NoResultException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.orcid.core.manager.v3.ResearchResourceManager;
import org.orcid.frontend.web.pagination.Page;
import org.orcid.frontend.web.pagination.ResearchResourcePaginator;
import org.orcid.frontend.web.util.BaseControllerTest;
import org.orcid.jaxb.model.v3.release.common.Visibility;
import org.orcid.pojo.ResearchResourceGroupPojo;
import org.orcid.test.DatabaseTest;
import org.orcid.test.OrcidJUnit4ClassRunner;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.web.WebAppConfiguration;

import com.google.common.collect.Lists;

@RunWith(OrcidJUnit4ClassRunner.class)
@WebAppConfiguration
@ContextConfiguration(locations = { "classpath:test-frontend-web-servlet.xml" })
/*
 * Kept as a database test. Every assertion in this file is DAO behaviour, not
 * controller behaviour: the paginator's grouping and title/date ordering, the
 * display_index that decides the default resource inside a group, the
 * visibility update, and above all testDeleteOne, whose whole point is that
 * ResearchResourceDaoImpl.removeResearchResource is scoped
 * "where r.orcid=:userOrcid and r.id=:researchResourceId". A mocked
 * ResearchResourceManager would return whatever the test told it to and prove
 * none of that. The delegation the controller does own is covered by mocks in
 * ResearchResourcesControllerTest.
 */
@Category(DatabaseTest.class)
public class ResearchResourceControllerTest extends BaseControllerTest {

    private static final List<String> DATA_FILES = Arrays.asList("/data/SourceClientDetailsEntityData.xml",
            "/data/ProfileEntityData.xml", "/data/RecordNameEntityData.xml", "/data/ClientDetailsEntityData.xml", "/data/OrgsEntityData.xml",
            "/data/ResearchResourceEntityData.xml", "/data/Oauth2TokenDetailsData.xml");

    @Resource
    private ResearchResourcesController controller;

    @Resource(name = "researchResourceManagerV3")
    private ResearchResourceManager researchResourceManager;

    @Captor
    private ArgumentCaptor<List<Long>> idsCaptor;

    @Mock
    private HttpServletRequest servletRequest;

    @BeforeClass
    public static void beforeClass() throws Exception {
        initDBUnitData(DATA_FILES);
    }

    @AfterClass
    public static void afterClass() throws Exception {
        removeDBUnitData(Lists.reverse(DATA_FILES));
    }

    // Get the index of the group with 2 resources in it.
    public int getBigGroupIndex(Page<ResearchResourceGroupPojo> page) {
        if (page.getGroups().get(0).getResearchResources().size() == 2)
            return 0;
        else
            return 1;
    }

    // Get the index of the group with 1 resources in it.
    public int getSmallGroupIndex(Page<ResearchResourceGroupPojo> page) {
        if (page.getGroups().get(0).getResearchResources().size() == 2)
            return 1;
        else
            return 0;
    }

    @Test
    public void testReadPage() {
        HttpSession session = mock(HttpSession.class);
        when(servletRequest.getSession()).thenReturn(session);
        Page<ResearchResourceGroupPojo> page = controller.getresearchResourcePage(0, 0, "title", true);
        assertNotNull(page);
        assertEquals(2, page.getTotalGroups());
        assertEquals(2, page.getGroups().size());

        // check we have one group of one and one group of two.
        assertEquals(2, page.getGroups().get(0).getResearchResources().size());
        assertEquals(1, page.getGroups().get(1).getResearchResources().size());        

        int bg = getBigGroupIndex(page); // has 2 rr
        int sg = getSmallGroupIndex(page); // has 1 rr

        // grouped dude
        assertEquals("work:external-identifier-id#1", page.getGroups().get(bg).getExternalIdentifiers().get(0).getExternalIdentifierId().getValue());
        assertEquals("the title2", page.getGroups().get(bg).getResearchResources().get(0).getTitle());
        assertEquals("the title", page.getGroups().get(bg).getResearchResources().get(1).getTitle());
        
        // in the big group, rr 1 has an org, 2 has higher display index (so is
        // the default and should be first in the list).
        assertEquals("2", page.getGroups().get(bg).getResearchResources().get(0).getPutCode());
        assertEquals("An institution", page.getGroups().get(bg).getResearchResources().get(1).getHosts().get(0).getName());
        assertEquals(page.getGroups().get(bg).getResearchResources().get(0), page.getGroups().get(bg).getDefaultResearchResource());

        // ungrouped dude
        assertEquals("work:external-identifier-id#2", page.getGroups().get(sg).getExternalIdentifiers().get(0).getExternalIdentifierId().getValue());
        assertEquals("the title3", page.getGroups().get(sg).getResearchResources().get(0).getTitle());
        assertEquals("the title3", page.getGroups().get(sg).getDefaultResearchResource().getTitle());
        assertEquals("3", page.getGroups().get(sg).getDefaultResearchResource().getPutCode());
        assertEquals(Visibility.PUBLIC, page.getGroups().get(sg).getDefaultResearchResource().getVisibility().getVisibility());
        assertEquals("3", page.getGroups().get(sg).getDefaultResearchResource().getDisplayIndex());

        this.testDeleteOne();
    }

    @Test
    public void testReadOne() {
        HttpSession session = mock(HttpSession.class);
        when(servletRequest.getSession()).thenReturn(session);
        org.orcid.pojo.ResearchResource rr = controller.getResearchResource(1);

        assertEquals("work:external-identifier-id#1", rr.getExternalIdentifiers().get(0).getExternalIdentifierId().getValue());
        assertEquals("the title", rr.getTitle());
        assertEquals("1", rr.getPutCode());
        assertEquals("PUBLIC", rr.getVisibility().getVisibility().name());
        assertEquals(2, rr.getItems().size());
        assertEquals("the resource name1", rr.getItems().get(0).getResourceName());
        assertEquals("An institution", rr.getItems().get(0).getHosts().get(0).getName());
        assertEquals("Another Institution", rr.getItems().get(0).getHosts().get(1).getName());
    }

    @Test
    public void testUpdateVis() {
        HttpSession session = mock(HttpSession.class);
        when(servletRequest.getSession()).thenReturn(session);

        controller.updateVisibilitys("2", "private");
        org.orcid.pojo.ResearchResource rrUpdated = controller.getResearchResource(2);
        assertEquals("PRIVATE", rrUpdated.getVisibility().getVisibility().name());

        controller.updateVisibilitys("2", "public");
        org.orcid.pojo.ResearchResource rrLast = controller.getResearchResource(2);
        assertEquals("PUBLIC", rrLast.getVisibility().getVisibility().name());
    }

    @Test
    public void testUpdateMax() {
        HttpSession session = mock(HttpSession.class);
        when(servletRequest.getSession()).thenReturn(session);

        Page<ResearchResourceGroupPojo> pageBefore = controller.getresearchResourcePage(0, 0, "title", true);
        int bgBefore = getBigGroupIndex(pageBefore);
        assertEquals("2", pageBefore.getGroups().get(bgBefore).getDefaultResearchResource().getPutCode());
        assertEquals("2", pageBefore.getGroups().get(bgBefore).getDefaultResearchResource().getDisplayIndex());

        controller.updateToMaxDisplay(1l);
        Page<ResearchResourceGroupPojo> pageAfter = controller.getresearchResourcePage(0, 0, "title", true);
        int bgAfter = getBigGroupIndex(pageAfter);
        assertEquals("4", pageAfter.getGroups().get(bgAfter).getDefaultResearchResource().getDisplayIndex());
        assertEquals("1", pageAfter.getGroups().get(bgAfter).getDefaultResearchResource().getPutCode());

        // set back
        controller.updateToMaxDisplay(2l);
        Page<ResearchResourceGroupPojo> pageLast = controller.getresearchResourcePage(0, 0, "title", true);
        int bgLast = getBigGroupIndex(pageLast);
        assertEquals("2", pageLast.getGroups().get(bgLast).getDefaultResearchResource().getPutCode());
    }

    @Test
    public void testSort() {
        HttpSession session = mock(HttpSession.class);
        when(servletRequest.getSession()).thenReturn(session);

        Page<ResearchResourceGroupPojo> page1 = controller.getresearchResourcePage(0, 0, ResearchResourcePaginator.TITLE_SORT_KEY, true);
        assertEquals("the title2", page1.getGroups().get(0).getDefaultResearchResource().getTitle());
        assertEquals("the title3", page1.getGroups().get(1).getDefaultResearchResource().getTitle());

        page1 = controller.getresearchResourcePage(0, 0, ResearchResourcePaginator.TITLE_SORT_KEY, false);
        assertEquals("the title3", page1.getGroups().get(0).getDefaultResearchResource().getTitle());
        assertEquals("the title2", page1.getGroups().get(1).getDefaultResearchResource().getTitle());

        page1 = controller.getresearchResourcePage(0, 0, ResearchResourcePaginator.DATE_SORT_KEY, true);
        assertEquals("the title3", page1.getGroups().get(0).getDefaultResearchResource().getTitle());
        assertEquals("the title2", page1.getGroups().get(1).getDefaultResearchResource().getTitle());

        page1 = controller.getresearchResourcePage(0, 0, ResearchResourcePaginator.DATE_SORT_KEY, false);
        assertEquals("the title2", page1.getGroups().get(0).getDefaultResearchResource().getTitle());
        assertEquals("the title3", page1.getGroups().get(1).getDefaultResearchResource().getTitle());
    }

    @Test
    public void removeResearchResourceOfAnotherRecordKeepsItsItemsTest() {
        HttpSession session = mock(HttpSession.class);
        when(servletRequest.getSession()).thenReturn(session);
        SecurityContextHolder.getContext().setAuthentication(getAuthentication("0000-0000-0000-0003"));
        controller.removeWork("1");

        SecurityContextHolder.getContext().setAuthentication(getAuthentication());
        org.orcid.pojo.ResearchResource rr = controller.getResearchResource(1);
        assertEquals(2, rr.getItems().size());
        assertEquals(2, rr.getItems().get(0).getHosts().size());
    }

    // note, invoked by testReadPage to prevent ordering issues
    public void testDeleteOne() {
        HttpSession session = mock(HttpSession.class);
        when(servletRequest.getSession()).thenReturn(session);
        controller.removeWork("3");
        try {
            controller.getResearchResource(3);
            fail();
        } catch (NoResultException nre) {

        }
    }

}
